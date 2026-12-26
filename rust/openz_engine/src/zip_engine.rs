use crate::error::{
    is_corrupt_or_decompress_text, is_password_error_text, EngineError, EngineResult,
};
use crate::model::{
    collect_files, display_name, match_selected, normalize_entry_name, resolve_extract_target,
    safe_resolve, set_mtime, ArchiveNode, ProgressReporter, TargetResolution, DEFAULT_BUFFER,
};
use std::fs::{self, File};
use std::io::{self, BufReader, BufWriter, Read, Write};
use std::path::{Path, PathBuf};
use time::OffsetDateTime;
use zip::result::ZipError;
use zip::write::SimpleFileOptions;
use zip::{AesMode, CompressionMethod, DateTime, ZipArchive, ZipWriter};

fn zip_dt_to_millis(dt: Option<DateTime>) -> i64 {
    let Some(dt) = dt else { return 0 };
    let Ok(odt) = OffsetDateTime::try_from(dt) else {
        return 0;
    };
    (odt.unix_timestamp_nanos() / 1_000_000) as i64
}

fn millis_to_zip_dt(millis: i64) -> Option<DateTime> {
    if millis <= 0 {
        return None;
    }
    let secs = millis / 1000;
    let odt = OffsetDateTime::from_unix_timestamp(secs).ok()?;
    DateTime::try_from(odt).ok()
}

fn map_zip_error(err: ZipError, password: Option<&str>, entry_encrypted: bool) -> EngineError {
    let has_pw = password.map(|s| !s.is_empty()).unwrap_or(false);
    match err {
        ZipError::InvalidPassword => {
            if has_pw {
                EngineError::WrongPassword
            } else {
                EngineError::PasswordRequired
            }
        }
        ZipError::UnsupportedArchive(msg) => {
            if is_password_error_text(msg) {
                if has_pw {
                    EngineError::WrongPassword
                } else {
                    EngineError::PasswordRequired
                }
            } else {
                EngineError::Other(msg.to_string())
            }
        }
        ZipError::Io(io_err) => {
            let msg = io_err.to_string();
            if is_password_error_text(&msg) {
                if has_pw {
                    EngineError::WrongPassword
                } else {
                    EngineError::PasswordRequired
                }
            } else if entry_encrypted
                && (matches!(io_err.kind(), io::ErrorKind::InvalidData | io::ErrorKind::UnexpectedEof)
                    || (has_pw && is_corrupt_or_decompress_text(&msg)))
            {
                if has_pw {
                    EngineError::WrongPassword
                } else {
                    EngineError::PasswordRequired
                }
            } else {
                EngineError::Io(io_err)
            }
        }
        other => {
            let msg = other.to_string();
            if is_password_error_text(&msg) {
                if has_pw {
                    EngineError::WrongPassword
                } else {
                    EngineError::PasswordRequired
                }
            } else if has_pw && entry_encrypted && is_corrupt_or_decompress_text(&msg) {
                EngineError::WrongPassword
            } else {
                EngineError::Other(msg)
            }
        }
    }
}

pub fn is_encrypted(path: &Path) -> bool {
    let Ok(file) = File::open(path) else {
        return false;
    };
    let Ok(mut archive) = ZipArchive::new(BufReader::new(file)) else {
        return false;
    };
    for i in 0..archive.len() {
        if let Ok(entry) = archive.by_index_raw(i) {
            if entry.encrypted() {
                return true;
            }
        }
    }
    false
}

pub fn list(path: &Path) -> EngineResult<Vec<ArchiveNode>> {
    let file = File::open(path)?;
    let mut archive = ZipArchive::new(BufReader::new(file))
        .map_err(|e| map_zip_error(e, None, false))?;
    let mut nodes = Vec::with_capacity(archive.len());
    for i in 0..archive.len() {
        let entry = archive
            .by_index_raw(i)
            .map_err(|e| map_zip_error(e, None, false))?;
        let full_name = entry.name().to_string();
        let is_directory = entry.is_dir() || full_name.ends_with('/') || full_name.ends_with('\\');
        nodes.push(ArchiveNode {
            name: display_name(&full_name),
            full_name,
            is_directory,
            size: entry.size() as i64,
            packed_size: entry.compressed_size() as i64,
            encrypted: entry.encrypted(),
            modified: zip_dt_to_millis(entry.last_modified()),
        });
    }
    Ok(nodes)
}

pub fn extract(
    path: &Path,
    password: Option<&str>,
    dest_dir: &Path,
    progress: &mut dyn ProgressReporter,
) -> EngineResult<Vec<String>> {
    let file = File::open(path)?;
    let mut archive = ZipArchive::new(BufReader::new(file))
        .map_err(|e| map_zip_error(e, password, false))?;

    let pw = password.filter(|s| !s.is_empty());
    let mut total_bytes: u64 = 0;
    let mut any_encrypted = false;
    let mut first_enc_idx: Option<usize> = None;
    let len = archive.len();
    for i in 0..len {
        let entry = archive
            .by_index_raw(i)
            .map_err(|e| map_zip_error(e, pw, false))?;
        let name = entry.name();
        let is_dir = entry.is_dir() || name.ends_with('/') || name.ends_with('\\');
        total_bytes = total_bytes.saturating_add(entry.size());
        if !is_dir && entry.encrypted() {
            any_encrypted = true;
            if first_enc_idx.is_none() {
                first_enc_idx = Some(i);
            }
        }
    }
    if any_encrypted && pw.is_none() {
        return Err(EngineError::PasswordRequired);
    }
    if let (Some(idx), Some(p)) = (first_enc_idx, pw) {
        let _probe = archive
            .by_index_decrypt(idx, p.as_bytes())
            .map_err(|e| map_zip_error(e, pw, true))?;
    }

    fs::create_dir_all(dest_dir)?;
    let total_bytes = total_bytes.max(1);
    let mut done_bytes: u64 = 0;
    let mut errors = Vec::new();
    let mut buf = vec![0u8; DEFAULT_BUFFER];
    let mut last_pct: i32 = -1;

    if len == 0 {
        progress.on_progress("", 100, 100);
    }

    for i in 0..len {
        if progress.is_cancelled() {
            break;
        }
        let (name, is_dir, encrypted, modified, entry_size) = {
            let entry = archive
                .by_index_raw(i)
                .map_err(|e| map_zip_error(e, pw, false))?;
            let n = entry.name().to_string();
            let dir = entry.is_dir() || n.ends_with('/') || n.ends_with('\\');
            (
                n,
                dir,
                entry.encrypted(),
                zip_dt_to_millis(entry.last_modified()),
                entry.size(),
            )
        };
        let pct = ((done_bytes.saturating_mul(100)) / total_bytes).min(100) as i32;
        if pct != last_pct {
            last_pct = pct;
            progress.on_progress(&name, pct, 100);
        }

        let target = match safe_resolve(dest_dir, &name) {
            Ok(p) => p,
            Err(e) => {
                errors.push(format!("{name}: {e}"));
                continue;
            }
        };

        if is_dir {
            if let Err(e) = fs::create_dir_all(&target) {
                errors.push(format!("{name}: {e}"));
            }
            continue;
        }

        let actual_target = match resolve_extract_target(target, &name, progress) {
            TargetResolution::Write(p) => p,
            TargetResolution::Skip => {
                done_bytes = done_bytes.saturating_add(entry_size);
                continue;
            }
            TargetResolution::Cancel => break,
        };

        if let Some(parent) = actual_target.parent() {
            let _ = fs::create_dir_all(parent);
        }

        let mut cancelled_mid_file = false;
        let res: EngineResult<()> = (|| {
            let mut zentry = if let Some(p) = pw {
                archive
                    .by_index_decrypt(i, p.as_bytes())
                    .map_err(|e| map_zip_error(e, pw, encrypted))?
            } else {
                archive
                    .by_index(i)
                    .map_err(|e| map_zip_error(e, None, encrypted))?
            };
            let out_file = File::create(&actual_target)?;
            let mut writer = BufWriter::with_capacity(DEFAULT_BUFFER, out_file);
            loop {
                if progress.is_cancelled() {
                    cancelled_mid_file = true;
                    break;
                }
                let n = zentry
                    .read(&mut buf)
                    .map_err(|e| map_zip_error(ZipError::Io(e), pw, encrypted))?;
                if n == 0 {
                    break;
                }
                writer.write_all(&buf[..n])?;
                done_bytes = done_bytes.saturating_add(n as u64);
                let pct = ((done_bytes.saturating_mul(100)) / total_bytes).min(100) as i32;
                if pct != last_pct {
                    last_pct = pct;
                    progress.on_progress(&name, pct, 100);
                }
            }
            if !cancelled_mid_file {
                writer.flush()?;
            }
            Ok(())
        })();

        if cancelled_mid_file {
            let _ = fs::remove_file(&actual_target);
            break;
        }

        match res {
            Ok(()) => set_mtime(&actual_target, modified),
            Err(EngineError::PasswordRequired) => {
                let _ = fs::remove_file(&actual_target);
                return Err(EngineError::PasswordRequired);
            }
            Err(EngineError::WrongPassword) => {
                let _ = fs::remove_file(&actual_target);
                return Err(EngineError::WrongPassword);
            }
            Err(e) => {
                let _ = fs::remove_file(&actual_target);
                errors.push(format!("{name}: {e}"));
            }
        }
    }
    if !progress.is_cancelled() {
        progress.on_progress("", 100, 100);
    }
    Ok(errors)
}

pub fn extract_entry(
    path: &Path,
    password: Option<&str>,
    entry_name: &str,
    dest: &Path,
) -> EngineResult<bool> {
    let wanted = normalize_entry_name(entry_name);
    let pw = password.filter(|s| !s.is_empty());
    let file = File::open(path)?;
    let mut archive = ZipArchive::new(BufReader::new(file))
        .map_err(|e| map_zip_error(e, pw, false))?;

    let mut found: Option<(usize, bool, bool)> = None;
    for i in 0..archive.len() {
        let entry = archive
            .by_index_raw(i)
            .map_err(|e| map_zip_error(e, pw, false))?;
        let name = entry.name();
        let is_dir = entry.is_dir() || name.ends_with('/') || name.ends_with('\\');
        if normalize_entry_name(name) == wanted {
            found = Some((i, is_dir, entry.encrypted()));
            break;
        }
    }

    let Some((idx, is_dir, encrypted)) = found else {
        return Ok(false);
    };
    if is_dir {
        fs::create_dir_all(dest)?;
        return Ok(true);
    }
    if encrypted && pw.is_none() {
        return Err(EngineError::PasswordRequired);
    }
    if let Some(parent) = dest.parent() {
        fs::create_dir_all(parent)?;
    }

    let res: EngineResult<()> = (|| {
        let mut zentry = if let Some(p) = pw {
            archive
                .by_index_decrypt(idx, p.as_bytes())
                .map_err(|e| map_zip_error(e, pw, encrypted))?
        } else {
            archive
                .by_index(idx)
                .map_err(|e| map_zip_error(e, None, encrypted))?
        };
        let mut writer = BufWriter::with_capacity(DEFAULT_BUFFER, File::create(dest)?);
        let mut buf = vec![0u8; DEFAULT_BUFFER];
        loop {
            let n = zentry
                .read(&mut buf)
                .map_err(|e| map_zip_error(ZipError::Io(e), pw, encrypted))?;
            if n == 0 {
                break;
            }
            writer.write_all(&buf[..n])?;
        }
        writer.flush()?;
        Ok(())
    })();

    if let Err(e) = res {
        let _ = fs::remove_file(dest);
        return Err(e);
    }
    Ok(true)
}

pub fn extract_selected(
    path: &Path,
    password: Option<&str>,
    inner_base: &str,
    selected: &[(String, bool)],
    dest_dir: &Path,
    progress: &mut dyn ProgressReporter,
) -> EngineResult<Vec<String>> {
    if selected.is_empty() {
        return Ok(Vec::new());
    }
    let pw = password.filter(|s| !s.is_empty());
    let file = File::open(path)?;
    let mut archive = ZipArchive::new(BufReader::new(file))
        .map_err(|e| map_zip_error(e, pw, false))?;

    let mut matched = Vec::new();
    let mut total_bytes: u64 = 0;
    let mut first_enc_idx: Option<usize> = None;
    for i in 0..archive.len() {
        let entry = archive
            .by_index_raw(i)
            .map_err(|e| map_zip_error(e, pw, false))?;
        let name = entry.name();
        let is_dir = entry.is_dir() || name.ends_with('/') || name.ends_with('\\');
        if let Some(rel) = match_selected(name, inner_base, selected) {
            total_bytes = total_bytes.saturating_add(entry.size());
            let enc = entry.encrypted();
            if !is_dir && enc && first_enc_idx.is_none() {
                first_enc_idx = Some(i);
            }
            matched.push((i, rel, is_dir, enc, entry.size()));
        }
    }

    if first_enc_idx.is_some() && pw.is_none() {
        return Err(EngineError::PasswordRequired);
    }
    if let (Some(idx), Some(p)) = (first_enc_idx, pw) {
        let _probe = archive
            .by_index_decrypt(idx, p.as_bytes())
            .map_err(|e| map_zip_error(e, pw, true))?;
    }

    fs::create_dir_all(dest_dir)?;
    let total_bytes = total_bytes.max(1);
    let mut done_bytes: u64 = 0;
    let mut errors = Vec::new();
    let mut buf = vec![0u8; DEFAULT_BUFFER];
    let mut last_pct: i32 = -1;

    for (idx, rel, is_dir, encrypted, entry_size) in matched {
        if progress.is_cancelled() {
            break;
        }
        let pct = ((done_bytes.saturating_mul(100)) / total_bytes).min(100) as i32;
        if pct != last_pct {
            last_pct = pct;
            progress.on_progress(&rel, pct, 100);
        }

        let target = match safe_resolve(dest_dir, &rel) {
            Ok(p) => p,
            Err(e) => {
                errors.push(format!("{rel}: {e}"));
                continue;
            }
        };
        if is_dir {
            let _ = fs::create_dir_all(&target);
            continue;
        }

        let actual_target = match resolve_extract_target(target, &rel, progress) {
            TargetResolution::Write(p) => p,
            TargetResolution::Skip => {
                done_bytes = done_bytes.saturating_add(entry_size);
                continue;
            }
            TargetResolution::Cancel => break,
        };

        if let Some(parent) = actual_target.parent() {
            let _ = fs::create_dir_all(parent);
        }

        let mut cancelled_mid_file = false;
        let res: EngineResult<()> = (|| {
            let mut zentry = if let Some(p) = pw {
                archive
                    .by_index_decrypt(idx, p.as_bytes())
                    .map_err(|e| map_zip_error(e, pw, encrypted))?
            } else {
                archive
                    .by_index(idx)
                    .map_err(|e| map_zip_error(e, None, encrypted))?
            };
            let mut writer = BufWriter::with_capacity(DEFAULT_BUFFER, File::create(&actual_target)?);
            loop {
                if progress.is_cancelled() {
                    cancelled_mid_file = true;
                    break;
                }
                let n = zentry
                    .read(&mut buf)
                    .map_err(|e| map_zip_error(ZipError::Io(e), pw, encrypted))?;
                if n == 0 {
                    break;
                }
                writer.write_all(&buf[..n])?;
                done_bytes = done_bytes.saturating_add(n as u64);
                let pct = ((done_bytes.saturating_mul(100)) / total_bytes).min(100) as i32;
                if pct != last_pct {
                    last_pct = pct;
                    progress.on_progress(&rel, pct, 100);
                }
            }
            if !cancelled_mid_file {
                writer.flush()?;
            }
            Ok(())
        })();

        if cancelled_mid_file {
            let _ = fs::remove_file(&actual_target);
            break;
        }

        match res {
            Ok(()) => {}
            Err(EngineError::PasswordRequired) => {
                let _ = fs::remove_file(&actual_target);
                return Err(EngineError::PasswordRequired);
            }
            Err(EngineError::WrongPassword) => {
                let _ = fs::remove_file(&actual_target);
                return Err(EngineError::WrongPassword);
            }
            Err(e) => {
                let _ = fs::remove_file(&actual_target);
                errors.push(format!("{rel}: {e}"));
            }
        }
    }
    Ok(errors)
}

fn make_options<'a>(
    password: Option<&'a str>,
    level: i32,
    modified_ms: i64,
) -> zip::write::FileOptions<'a, ()> {
    let mut opts = if level <= 0 {
        zip::write::FileOptions::default().compression_method(CompressionMethod::Stored)
    } else {
        zip::write::FileOptions::default()
            .compression_method(CompressionMethod::Deflated)
            .compression_level(Some(level.clamp(1, 9) as i64))
    };
    if let Some(dt) = millis_to_zip_dt(modified_ms) {
        opts = opts.last_modified_time(dt);
    }
    if let Some(pw) = password.filter(|s| !s.is_empty()) {
        opts = opts.with_aes_encryption(AesMode::Aes256, pw);
    }
    opts
}

pub fn create(
    sources: &[(PathBuf, String)],
    dest: &Path,
    password: Option<&str>,
    level: i32,
    progress: &mut dyn ProgressReporter,
) -> EngineResult<()> {
    if sources.is_empty() {
        return Err(EngineError::Other("Nothing to compress".to_string()));
    }
    let files = collect_files(sources, Some(dest));
    if files.is_empty() {
        return Err(EngineError::Other(
            "Nothing to compress — select at least one file or folder".to_string(),
        ));
    }

    if let Some(parent) = dest.parent() {
        fs::create_dir_all(parent)?;
    }

    let total_bytes: u64 = files
        .iter()
        .filter(|f| !f.is_directory)
        .map(|f| f.size)
        .sum::<u64>()
        .max(1);
    let mut done_bytes: u64 = 0;
    let mut last_pct: i32 = -1;

    let out_file = File::create(dest)?;
    let mut writer = ZipWriter::new(BufWriter::with_capacity(DEFAULT_BUFFER, out_file));
    let mut buf = vec![0u8; DEFAULT_BUFFER];

    let all_names: Vec<String> = files.iter().map(|f| f.name.clone()).collect();
    for item in &files {
        if progress.is_cancelled() {
            break;
        }
        let pct = ((done_bytes.saturating_mul(100)) / total_bytes).min(100) as i32;
        if pct != last_pct {
            last_pct = pct;
            progress.on_progress(&item.name, pct, 100);
        }

        if item.is_directory {
            let prefix = format!("{}/", item.name);
            let has_children = all_names.iter().any(|n| n.starts_with(&prefix));
            if !has_children {
                let dir_opts = SimpleFileOptions::default()
                    .compression_method(CompressionMethod::Stored);
                writer
                    .add_directory(prefix, dir_opts)
                    .map_err(|e| EngineError::Other(e.to_string()))?;
            }
        } else {
            let opts = make_options(password, level, item.modified_ms);
            writer
                .start_file(&item.name, opts)
                .map_err(|e| EngineError::Other(e.to_string()))?;
            let mut input = BufReader::with_capacity(DEFAULT_BUFFER, File::open(&item.path)?);
            loop {
                if progress.is_cancelled() {
                    break;
                }
                let n = input.read(&mut buf)?;
                if n == 0 {
                    break;
                }
                writer.write_all(&buf[..n])?;
                done_bytes = done_bytes.saturating_add(n as u64);
                let pct = ((done_bytes.saturating_mul(100)) / total_bytes).min(100) as i32;
                if pct != last_pct {
                    last_pct = pct;
                    progress.on_progress(&item.name, pct, 100);
                }
            }
        }
    }

    writer
        .finish()
        .map_err(|e| EngineError::Other(e.to_string()))?;
    progress.on_progress("", 100, 100);
    Ok(())
}

fn rewrite_zip<F>(
    archive_path: &Path,
    skip_targets: &[(String, bool)],
    add_fn: F,
) -> EngineResult<()>
where
    F: FnOnce(&mut ZipWriter<BufWriter<File>>) -> EngineResult<()>,
{
    let parent = archive_path.parent().unwrap_or_else(|| Path::new("."));
    let tmp_name = format!(
        ".openz_tmp_{}_{}",
        std::process::id(),
        archive_path
            .file_name()
            .and_then(|n| n.to_str())
            .unwrap_or("archive.zip")
    );
    let tmp_path = parent.join(tmp_name);

    let res: EngineResult<()> = (|| {
        let in_file = File::open(archive_path)?;
        let mut archive = ZipArchive::new(BufReader::new(in_file))
            .map_err(|e| map_zip_error(e, None, false))?;
        let out_file = File::create(&tmp_path)?;
        let mut writer = ZipWriter::new(BufWriter::with_capacity(DEFAULT_BUFFER, out_file));

        for i in 0..archive.len() {
            let entry = archive
                .by_index_raw(i)
                .map_err(|e| map_zip_error(e, None, false))?;
            let norm = normalize_entry_name(entry.name());
            let should_skip = skip_targets.iter().any(|(target, is_dir)| {
                if *is_dir {
                    norm == *target || norm.starts_with(&format!("{target}/"))
                } else {
                    norm == *target
                }
            });
            if should_skip {
                continue;
            }
            writer
                .raw_copy_file(entry)
                .map_err(|e| EngineError::Other(e.to_string()))?;
        }

        add_fn(&mut writer)?;
        writer
            .finish()
            .map_err(|e| EngineError::Other(e.to_string()))?;
        Ok(())
    })();

    if let Err(e) = res {
        let _ = fs::remove_file(&tmp_path);
        return Err(e);
    }
    fs::rename(&tmp_path, archive_path)?;
    Ok(())
}

pub fn update_entry(
    archive_path: &Path,
    entry_path: &str,
    replacement: &Path,
    password: Option<&str>,
) -> EngineResult<()> {
    add_file(archive_path, replacement, entry_path, password, 6)
}

pub fn delete_entries(archive_path: &Path, entry_paths: &[String]) -> EngineResult<()> {
    let skip: Vec<(String, bool)> = entry_paths
        .iter()
        .filter_map(|s| {
            let is_dir = s.ends_with('/') || s.ends_with('\\');
            let norm = normalize_entry_name(s);
            if norm.is_empty() {
                None
            } else {
                Some((norm, is_dir))
            }
        })
        .collect();
    rewrite_zip(archive_path, &skip, |_writer| Ok(()))
}

pub fn add_file(
    archive_path: &Path,
    source: &Path,
    entry_path: &str,
    password: Option<&str>,
    level: i32,
) -> EngineResult<()> {
    let norm = normalize_entry_name(entry_path);
    let skip = vec![(norm.clone(), false)];
    rewrite_zip(archive_path, &skip, |writer| {
        let opts = make_options(password, level, 0);
        writer
            .start_file(&norm, opts)
            .map_err(|e| EngineError::Other(e.to_string()))?;
        let mut input = BufReader::with_capacity(DEFAULT_BUFFER, File::open(source)?);
        let mut buf = vec![0u8; DEFAULT_BUFFER];
        loop {
            let n = input.read(&mut buf)?;
            if n == 0 {
                break;
            }
            writer.write_all(&buf[..n])?;
        }
        Ok(())
    })
}
