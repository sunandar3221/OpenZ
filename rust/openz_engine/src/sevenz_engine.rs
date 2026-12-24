use crate::error::{
    is_corrupt_or_decompress_text, is_password_error_text, EngineError, EngineResult,
};
use crate::model::{
    collect_files, display_name, match_selected, normalize_entry_name, safe_resolve, set_mtime,
    ArchiveNode, ProgressReporter, DEFAULT_BUFFER,
};
use sevenz_rust2::encoder_options::{AesEncoderOptions, Lzma2Options};
use sevenz_rust2::{ArchiveEntry, ArchiveReader, ArchiveWriter, NtTime, Password};
use std::fs::{self, File};
use std::io::{BufReader, BufWriter, Write};
use std::path::{Path, PathBuf};

fn map_7z_error(msg: &str, password: Option<&str>) -> EngineError {
    let has_pw = password.map(|s| !s.is_empty()).unwrap_or(false);
    if is_password_error_text(msg) {
        if has_pw {
            EngineError::WrongPassword
        } else {
            EngineError::PasswordRequired
        }
    } else if has_pw && is_corrupt_or_decompress_text(msg) {
        EngineError::WrongPassword
    } else {
        EngineError::Other(msg.to_string())
    }
}

fn nt_to_millis(t: NtTime) -> i64 {
    std::time::SystemTime::from(t)
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

const ID_AES256SHA256: &[u8] = &[0x06, 0xF1, 0x07, 0x01];

fn entry_is_encrypted(archive: &sevenz_rust2::Archive, entry_index: usize) -> bool {
    if let Some(Some(block_idx)) = archive.stream_map.file_block_index.get(entry_index) {
        if let Some(block) = archive.blocks.get(*block_idx) {
            return block
                .coders
                .iter()
                .any(|c| c.encoder_method_id() == ID_AES256SHA256);
        }
    }
    false
}

pub fn is_encrypted(path: &Path) -> bool {
    let Ok(mut reader) = ArchiveReader::open(path, Password::empty()) else {
        return true;
    };
    let archive = reader.archive();
    for (idx, _entry) in archive.files.iter().enumerate() {
        if entry_is_encrypted(archive, idx) {
            return true;
        }
    }
    // Check if any coder in any block uses AES256SHA256
    for block in &archive.blocks {
        if block
            .coders
            .iter()
            .any(|c| c.encoder_method_id() == ID_AES256SHA256)
        {
            return true;
        }
    }
    // Probe reading first non-empty file stream if header didn't reveal it
    let mut encrypted = false;
    let res = reader.for_each_entries(|entry, r| {
        if !entry.is_directory() && entry.size() > 0 {
            let mut one = [0u8; 1];
            if let Err(e) = r.read(&mut one) {
                if is_password_error_text(&e.to_string()) {
                    encrypted = true;
                }
            }
            return Ok(false);
        }
        Ok(true)
    });
    if let Err(e) = res {
        if is_password_error_text(&e.to_string()) {
            return true;
        }
    }
    encrypted
}

pub fn list(
    path: &Path,
    password: Option<&str>,
    progress: &mut dyn ProgressReporter,
) -> EngineResult<Vec<ArchiveNode>> {
    let pw_opt = password.filter(|s| !s.is_empty());
    let pw = match pw_opt {
        Some(p) => Password::from(p),
        None => Password::empty(),
    };
    let reader = ArchiveReader::open(path, pw).map_err(|e| map_7z_error(&e.to_string(), pw_opt))?;
    let archive = reader.archive();
    let mut nodes = Vec::with_capacity(archive.files.len());
    for (idx, entry) in archive.files.iter().enumerate() {
        if progress.is_cancelled() {
            break;
        }
        let full_name = entry.name().to_string();
        progress.on_progress(&full_name, (idx + 1) as i32, 0);
        let modified = if entry.has_last_modified_date {
            nt_to_millis(entry.last_modified_date())
        } else {
            0
        };
        let encrypted = entry_is_encrypted(archive, idx) || pw_opt.is_some();
        nodes.push(ArchiveNode {
            name: display_name(&full_name),
            full_name,
            is_directory: entry.is_directory(),
            size: entry.size() as i64,
            packed_size: -1,
            encrypted,
            modified,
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
    fs::create_dir_all(dest_dir)?;
    let pw_opt = password.filter(|s| !s.is_empty());
    let pw = match pw_opt {
        Some(p) => Password::from(p),
        None => Password::empty(),
    };
    let mut reader =
        ArchiveReader::open(path, pw).map_err(|e| map_7z_error(&e.to_string(), pw_opt))?;
    let total_bytes: u64 = reader
        .archive()
        .files
        .iter()
        .map(|e| e.size())
        .sum::<u64>()
        .max(1);
    let mut done_bytes: u64 = 0;
    let mut errors = Vec::new();
    let mut fatal_err: Option<EngineError> = None;
    let mut buf = vec![0u8; DEFAULT_BUFFER];

    let res = reader.for_each_entries(|entry, r| {
        if progress.is_cancelled() {
            return Ok(false);
        }
        let name = entry.name().to_string();
        let pct = ((done_bytes.saturating_mul(100)) / total_bytes).min(100) as i32;
        progress.on_progress(&name, pct, 100);

        let target = match safe_resolve(dest_dir, &name) {
            Ok(p) => p,
            Err(e) => {
                errors.push(format!("{name}: {e}"));
                return Ok(true);
            }
        };

        if entry.is_directory() {
            if let Err(e) = fs::create_dir_all(&target) {
                errors.push(format!("{name}: {e}"));
            }
            return Ok(true);
        }

        if let Some(parent) = target.parent() {
            let _ = fs::create_dir_all(parent);
        }

        let write_res: Result<(), String> = (|| {
            let mut writer =
                BufWriter::with_capacity(DEFAULT_BUFFER, File::create(&target).map_err(|e| e.to_string())?);
            loop {
                let n = r.read(&mut buf).map_err(|e| e.to_string())?;
                if n == 0 {
                    break;
                }
                writer.write_all(&buf[..n]).map_err(|e| e.to_string())?;
                done_bytes = done_bytes.saturating_add(n as u64);
                let pct = ((done_bytes.saturating_mul(100)) / total_bytes).min(100) as i32;
                progress.on_progress(&name, pct, 100);
            }
            writer.flush().map_err(|e| e.to_string())?;
            Ok(())
        })();

        match write_res {
            Ok(()) => {
                if entry.has_last_modified_date {
                    set_mtime(&target, nt_to_millis(entry.last_modified_date()));
                }
            }
            Err(msg) => {
                let mapped = map_7z_error(&msg, pw_opt);
                if matches!(mapped, EngineError::PasswordRequired | EngineError::WrongPassword) {
                    let _ = fs::remove_file(&target);
                    fatal_err = Some(mapped);
                    return Ok(false);
                }
                errors.push(format!("{name}: {msg}"));
            }
        }
        Ok(true)
    });

    if let Some(err) = fatal_err {
        return Err(err);
    }
    if let Err(e) = res {
        return Err(map_7z_error(&e.to_string(), pw_opt));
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
    let pw_opt = password.filter(|s| !s.is_empty());
    let pw = match pw_opt {
        Some(p) => Password::from(p),
        None => Password::empty(),
    };
    let mut reader =
        ArchiveReader::open(path, pw).map_err(|e| map_7z_error(&e.to_string(), pw_opt))?;
    let mut found = false;
    let mut fatal_err: Option<EngineError> = None;
    let mut buf = vec![0u8; DEFAULT_BUFFER];

    let res = reader.for_each_entries(|entry, r| {
        if normalize_entry_name(entry.name()) != wanted {
            return Ok(true);
        }
        found = true;
        if entry.is_directory() {
            let _ = fs::create_dir_all(dest);
            return Ok(false);
        }
        if let Some(parent) = dest.parent() {
            let _ = fs::create_dir_all(parent);
        }
        let write_res: Result<(), String> = (|| {
            let mut writer =
                BufWriter::with_capacity(DEFAULT_BUFFER, File::create(dest).map_err(|e| e.to_string())?);
            loop {
                let n = r.read(&mut buf).map_err(|e| e.to_string())?;
                if n == 0 {
                    break;
                }
                writer.write_all(&buf[..n]).map_err(|e| e.to_string())?;
            }
            writer.flush().map_err(|e| e.to_string())?;
            Ok(())
        })();
        if let Err(msg) = write_res {
            let _ = fs::remove_file(dest);
            fatal_err = Some(map_7z_error(&msg, pw_opt));
        }
        Ok(false)
    });

    if let Some(err) = fatal_err {
        return Err(err);
    }
    if let Err(e) = res {
        return Err(map_7z_error(&e.to_string(), pw_opt));
    }
    Ok(found)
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
    fs::create_dir_all(dest_dir)?;
    let pw_opt = password.filter(|s| !s.is_empty());
    let pw = match pw_opt {
        Some(p) => Password::from(p),
        None => Password::empty(),
    };
    let mut reader =
        ArchiveReader::open(path, pw).map_err(|e| map_7z_error(&e.to_string(), pw_opt))?;
    let mut errors = Vec::new();
    let mut fatal_err: Option<EngineError> = None;
    let mut done = 0i32;
    let mut buf = vec![0u8; DEFAULT_BUFFER];

    let res = reader.for_each_entries(|entry, r| {
        if progress.is_cancelled() {
            return Ok(false);
        }
        let Some(rel) = match_selected(entry.name(), inner_base, selected) else {
            return Ok(true);
        };
        done += 1;
        progress.on_progress(&rel, done, 0);

        let target = match safe_resolve(dest_dir, &rel) {
            Ok(p) => p,
            Err(e) => {
                errors.push(format!("{rel}: {e}"));
                return Ok(true);
            }
        };
        if entry.is_directory() {
            let _ = fs::create_dir_all(&target);
            return Ok(true);
        }
        if let Some(parent) = target.parent() {
            let _ = fs::create_dir_all(parent);
        }
        let write_res: Result<(), String> = (|| {
            let mut writer =
                BufWriter::with_capacity(DEFAULT_BUFFER, File::create(&target).map_err(|e| e.to_string())?);
            loop {
                let n = r.read(&mut buf).map_err(|e| e.to_string())?;
                if n == 0 {
                    break;
                }
                writer.write_all(&buf[..n]).map_err(|e| e.to_string())?;
            }
            writer.flush().map_err(|e| e.to_string())?;
            Ok(())
        })();
        if let Err(msg) = write_res {
            let _ = fs::remove_file(&target);
            let mapped = map_7z_error(&msg, pw_opt);
            if matches!(mapped, EngineError::PasswordRequired | EngineError::WrongPassword) {
                fatal_err = Some(mapped);
                return Ok(false);
            }
            errors.push(format!("{rel}: {msg}"));
        }
        Ok(true)
    });

    if let Some(err) = fatal_err {
        return Err(err);
    }
    if let Err(e) = res {
        return Err(map_7z_error(&e.to_string(), pw_opt));
    }
    Ok(errors)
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

    let mut writer =
        ArchiveWriter::create(dest).map_err(|e| EngineError::Other(e.to_string()))?;

    let lzma = Lzma2Options::from_level(level.clamp(0, 9) as u32);
    if let Some(pw) = password.filter(|s| !s.is_empty()) {
        writer.set_content_methods(vec![
            AesEncoderOptions::new(pw.into()).into(),
            lzma.into(),
        ]);
    } else {
        writer.set_content_methods(vec![lzma.into()]);
    }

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
            let entry_name = if item.name.ends_with('/') {
                item.name.clone()
            } else {
                format!("{}/", item.name)
            };
            let entry = ArchiveEntry::new_directory(&entry_name);
            writer
                .push_archive_entry(entry, None::<File>)
                .map_err(|e| EngineError::Other(e.to_string()))?;
        } else {
            let entry = ArchiveEntry::from_path(&item.path, item.name.clone());
            let file = BufReader::with_capacity(DEFAULT_BUFFER, File::open(&item.path)?);
            writer
                .push_archive_entry(entry, Some(file))
                .map_err(|e| EngineError::Other(e.to_string()))?;
            done_bytes = done_bytes.saturating_add(item.size);
            let pct = ((done_bytes.saturating_mul(100)) / total_bytes).min(100) as i32;
            if pct != last_pct {
                last_pct = pct;
                progress.on_progress(&item.name, pct, 100);
            }
        }
    }

    writer
        .finish()
        .map_err(|e| EngineError::Other(e.to_string()))?;
    progress.on_progress("", 100, 100);
    Ok(())
}
