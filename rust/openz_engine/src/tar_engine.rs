use crate::error::{EngineError, EngineResult};
use crate::model::{
    collect_files, display_name, match_selected, normalize_entry_name, resolve_extract_target,
    safe_resolve, set_mtime, ArchiveFormat, ArchiveNode, CollectedFile, ProgressReporter,
    TargetResolution, DEFAULT_BUFFER, MAX_PROBE,
};
use bzip2::read::BzDecoder;
use bzip2::write::BzEncoder;
use bzip2::Compression as BzCompression;
use flate2::read::GzDecoder;
use flate2::write::GzEncoder;
use flate2::Compression as GzCompression;
use lz4_flex::frame::{FrameDecoder as Lz4Decoder, FrameEncoder as Lz4Encoder};
use lzma_rust2::{XzOptions, XzReader, XzWriter};
use std::fs::{self, File};
use std::io::{self, BufReader, BufWriter, Read, Write};
use std::path::{Path, PathBuf};
use std::time::UNIX_EPOCH;
use tar::{Archive as TarArchive, Builder as TarBuilder, EntryType, Header, HeaderMode};
use zstd::stream::{read::Decoder as ZstdDecoder, write::Encoder as ZstdEncoder};

fn open_stream_reader(path: &Path, format: ArchiveFormat) -> EngineResult<Box<dyn Read>> {
    let base = BufReader::with_capacity(DEFAULT_BUFFER, File::open(path)?);
    let reader: Box<dyn Read> = match format {
        ArchiveFormat::TarGz | ArchiveFormat::Gzip => Box::new(GzDecoder::new(base)),
        ArchiveFormat::TarBz2 | ArchiveFormat::Bzip2 => Box::new(BzDecoder::new(base)),
        ArchiveFormat::TarXz | ArchiveFormat::Xz => Box::new(XzReader::new(base, false)),
        ArchiveFormat::TarZst | ArchiveFormat::Zstd => {
            Box::new(ZstdDecoder::new(base).map_err(EngineError::Io)?)
        }
        ArchiveFormat::TarLz4 | ArchiveFormat::Lz4 => Box::new(Lz4Decoder::new(base)),
        _ => Box::new(base),
    };
    Ok(reader)
}

fn single_stream_name(path: &Path, format: ArchiveFormat) -> String {
    let name = path
        .file_name()
        .and_then(|n| n.to_str())
        .unwrap_or("output");
    let suffix = format!(".{}", format.extension());
    let lower = name.to_ascii_lowercase();
    if lower.ends_with(&suffix) {
        let keep = name.len() - suffix.len();
        if name.is_char_boundary(keep) && keep > 0 {
            return name[..keep].to_string();
        }
    }
    format!("{name}.out")
}

fn single_stream_size(path: &Path, format: ArchiveFormat) -> i64 {
    let Ok(mut reader) = open_stream_reader(path, format) else {
        return -1;
    };
    let mut total: u64 = 0;
    let mut buf = vec![0u8; DEFAULT_BUFFER];
    loop {
        match reader.read(&mut buf) {
            Ok(0) => break,
            Ok(n) => {
                total = total.saturating_add(n as u64);
                if total > MAX_PROBE {
                    break;
                }
            }
            Err(_) => return -1,
        }
    }
    total as i64
}

fn copy_with_cancel(
    reader: &mut dyn Read,
    dest: &Path,
    buf: &mut [u8],
    progress: Option<&mut dyn ProgressReporter>,
) -> io::Result<bool> {
    let f = File::create(dest)?;
    let mut writer = BufWriter::with_capacity(DEFAULT_BUFFER, f);
    let mut progress = progress;
    loop {
        if let Some(p) = progress.as_deref_mut() {
            if p.is_cancelled() {
                drop(writer);
                let _ = fs::remove_file(dest);
                return Ok(false);
            }
        }
        let n = match reader.read(buf) {
            Ok(n) => n,
            Err(e) => {
                drop(writer);
                let _ = fs::remove_file(dest);
                return Err(e);
            }
        };
        if n == 0 {
            break;
        }
        if let Err(e) = writer.write_all(&buf[..n]) {
            drop(writer);
            let _ = fs::remove_file(dest);
            return Err(e);
        }
    }
    if let Err(e) = writer.flush() {
        drop(writer);
        let _ = fs::remove_file(dest);
        return Err(e);
    }
    Ok(true)
}

fn is_supported_regular_entry(entry_type: EntryType) -> bool {
    matches!(
        entry_type,
        EntryType::Regular | EntryType::GNUSparse | EntryType::Continuous
    )
}

pub fn list(
    path: &Path,
    format: ArchiveFormat,
    progress: &mut dyn ProgressReporter,
) -> EngineResult<Vec<ArchiveNode>> {
    if format.is_single_stream() {
        let name = single_stream_name(path, format);
        let meta = fs::metadata(path).ok();
        let packed_size = meta.as_ref().map(|m| m.len() as i64).unwrap_or(-1);
        let modified = meta
            .as_ref()
            .and_then(|m| m.modified().ok())
            .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
            .map(|d| d.as_millis() as i64)
            .unwrap_or(0);
        return Ok(vec![ArchiveNode {
            name: name.clone(),
            full_name: name,
            is_directory: false,
            size: single_stream_size(path, format),
            packed_size,
            encrypted: false,
            modified,
        }]);
    }

    let reader = open_stream_reader(path, format)?;
    let mut archive = TarArchive::new(reader);
    let mut nodes = Vec::new();
    let entries = archive.entries().map_err(EngineError::Io)?;
    for (idx, item) in entries.enumerate() {
        if progress.is_cancelled() {
            break;
        }
        let entry = match item {
            Ok(e) => e,
            Err(e) => return Err(EngineError::Io(e)),
        };
        let raw_name = entry
            .path()
            .map(|p| p.to_string_lossy().replace('\\', "/"))
            .unwrap_or_default();
        let norm = normalize_entry_name(&raw_name);
        if norm.is_empty() {
            continue;
        }
        let header = entry.header();
        let is_directory = header.entry_type().is_dir();
        let full_name = if is_directory && !norm.ends_with('/') {
            format!("{norm}/")
        } else {
            norm
        };
        progress.on_progress(&full_name, (idx + 1) as i32, 0);
        let size = header.size().unwrap_or(0) as i64;
        let modified = header.mtime().map(|s| (s as i64) * 1000).unwrap_or(0);
        nodes.push(ArchiveNode {
            name: display_name(&full_name),
            full_name,
            is_directory,
            size,
            packed_size: -1,
            encrypted: false,
            modified,
        });
    }
    Ok(nodes)
}

pub fn extract(
    path: &Path,
    format: ArchiveFormat,
    dest_dir: &Path,
    progress: &mut dyn ProgressReporter,
) -> EngineResult<Vec<String>> {
    fs::create_dir_all(dest_dir)?;
    let mut errors = Vec::new();
    let mut buf = vec![0u8; DEFAULT_BUFFER];

    if format.is_single_stream() {
        let name = single_stream_name(path, format);
        let target = safe_resolve(dest_dir, &name)?;
        let actual_target = match resolve_extract_target(target, &name, progress) {
            TargetResolution::Write(p) => p,
            TargetResolution::Skip | TargetResolution::Cancel => return Ok(errors),
        };
        if let Some(parent) = actual_target.parent() {
            let _ = fs::create_dir_all(parent);
        }
        match open_stream_reader(path, format).and_then(|mut r| {
            copy_with_cancel(&mut r, &actual_target, &mut buf, Some(progress))
                .map_err(EngineError::Io)
        }) {
            Ok(true) => progress.on_progress(&name, 1, 1),
            Ok(false) => {}
            Err(e) => errors.push(format!("{name}: {e}")),
        }
        return Ok(errors);
    }

    let reader = open_stream_reader(path, format)?;
    let mut archive = TarArchive::new(reader);
    let entries = archive.entries().map_err(EngineError::Io)?;
    let mut done = 0i32;

    for item in entries {
        if progress.is_cancelled() {
            break;
        }
        let mut entry = match item {
            Ok(e) => e,
            Err(e) => {
                errors.push(e.to_string());
                break;
            }
        };
        let raw_name = entry
            .path()
            .map(|p| p.to_string_lossy().replace('\\', "/"))
            .unwrap_or_default();
        let name = normalize_entry_name(&raw_name);
        if name.is_empty() {
            continue;
        }
        let entry_type = entry.header().entry_type();
        if !entry_type.is_dir() && !is_supported_regular_entry(entry_type) {
            continue;
        }
        done += 1;
        progress.on_progress(&name, done, 0);

        let target = match safe_resolve(dest_dir, &name) {
            Ok(p) => p,
            Err(e) => {
                errors.push(format!("{name}: {e}"));
                continue;
            }
        };
        if entry_type.is_dir() {
            if let Err(e) = fs::create_dir_all(&target) {
                errors.push(format!("{name}: {e}"));
            }
        } else {
            let actual_target = match resolve_extract_target(target, &name, progress) {
                TargetResolution::Write(p) => p,
                TargetResolution::Skip => continue,
                TargetResolution::Cancel => break,
            };
            if let Some(parent) = actual_target.parent() {
                let _ = fs::create_dir_all(parent);
            }
            let modified = entry.header().mtime().map(|s| (s as i64) * 1000).unwrap_or(0);
            match copy_with_cancel(&mut entry, &actual_target, &mut buf, Some(progress)) {
                Ok(true) => set_mtime(&actual_target, modified),
                Ok(false) => break,
                Err(e) => errors.push(format!("{name}: {e}")),
            }
        }
    }
    Ok(errors)
}

pub fn extract_entry(
    path: &Path,
    format: ArchiveFormat,
    entry_name: &str,
    dest: &Path,
) -> EngineResult<bool> {
    let wanted = normalize_entry_name(entry_name);
    let mut buf = vec![0u8; DEFAULT_BUFFER];
    if format.is_single_stream() {
        if single_stream_name(path, format) != wanted {
            return Ok(false);
        }
        if let Some(parent) = dest.parent() {
            fs::create_dir_all(parent)?;
        }
        let mut r = open_stream_reader(path, format)?;
        copy_with_cancel(&mut r, dest, &mut buf, None)?;
        return Ok(true);
    }

    let reader = open_stream_reader(path, format)?;
    let mut archive = TarArchive::new(reader);
    for item in archive.entries().map_err(EngineError::Io)? {
        let mut entry = item.map_err(EngineError::Io)?;
        let name = entry
            .path()
            .map(|p| normalize_entry_name(&p.to_string_lossy()))
            .unwrap_or_default();
        if name != wanted {
            continue;
        }
        if entry.header().entry_type().is_dir() {
            fs::create_dir_all(dest)?;
            return Ok(true);
        }
        if let Some(parent) = dest.parent() {
            fs::create_dir_all(parent)?;
        }
        copy_with_cancel(&mut entry, dest, &mut buf, None)?;
        return Ok(true);
    }
    Ok(false)
}

pub fn extract_selected(
    path: &Path,
    format: ArchiveFormat,
    inner_base: &str,
    selected: &[(String, bool)],
    dest_dir: &Path,
    progress: &mut dyn ProgressReporter,
) -> EngineResult<Vec<String>> {
    if selected.is_empty() {
        return Ok(Vec::new());
    }
    fs::create_dir_all(dest_dir)?;
    let mut errors = Vec::new();
    let mut buf = vec![0u8; DEFAULT_BUFFER];

    if format.is_single_stream() {
        let name = single_stream_name(path, format);
        let Some(rel) = match_selected(&name, inner_base, selected) else {
            return Ok(errors);
        };
        let target = safe_resolve(dest_dir, &rel)?;
        let actual_target = match resolve_extract_target(target, &rel, progress) {
            TargetResolution::Write(p) => p,
            TargetResolution::Skip | TargetResolution::Cancel => return Ok(errors),
        };
        if let Some(parent) = actual_target.parent() {
            let _ = fs::create_dir_all(parent);
        }
        match open_stream_reader(path, format).and_then(|mut r| {
            copy_with_cancel(&mut r, &actual_target, &mut buf, Some(progress))
                .map_err(EngineError::Io)
        }) {
            Ok(true) => progress.on_progress(&rel, 1, 1),
            Ok(false) => {}
            Err(e) => errors.push(format!("{rel}: {e}")),
        }
        return Ok(errors);
    }

    let reader = open_stream_reader(path, format)?;
    let mut archive = TarArchive::new(reader);
    let mut done = 0i32;

    for item in archive.entries().map_err(EngineError::Io)? {
        if progress.is_cancelled() {
            break;
        }
        let mut entry = match item {
            Ok(e) => e,
            Err(e) => {
                errors.push(e.to_string());
                break;
            }
        };
        let raw_name = entry
            .path()
            .map(|p| p.to_string_lossy().replace('\\', "/"))
            .unwrap_or_default();
        let entry_type = entry.header().entry_type();
        if !entry_type.is_dir() && !is_supported_regular_entry(entry_type) {
            continue;
        }
        let Some(rel) = match_selected(&raw_name, inner_base, selected) else {
            continue;
        };
        done += 1;
        progress.on_progress(&rel, done, 0);

        let target = match safe_resolve(dest_dir, &rel) {
            Ok(p) => p,
            Err(e) => {
                errors.push(format!("{rel}: {e}"));
                continue;
            }
        };
        if entry_type.is_dir() {
            let _ = fs::create_dir_all(&target);
        } else {
            let actual_target = match resolve_extract_target(target, &rel, progress) {
                TargetResolution::Write(p) => p,
                TargetResolution::Skip => continue,
                TargetResolution::Cancel => break,
            };
            if let Some(parent) = actual_target.parent() {
                let _ = fs::create_dir_all(parent);
            }
            let modified = entry.header().mtime().map(|s| (s as i64) * 1000).unwrap_or(0);
            match copy_with_cancel(&mut entry, &actual_target, &mut buf, Some(progress)) {
                Ok(true) => set_mtime(&actual_target, modified),
                Ok(false) => break,
                Err(e) => errors.push(format!("{rel}: {e}")),
            }
        }
    }
    Ok(errors)
}

pub fn create(
    sources: &[(PathBuf, String)],
    dest: &Path,
    format: ArchiveFormat,
    level: i32,
    progress: &mut dyn ProgressReporter,
) -> EngineResult<()> {
    if sources.is_empty() {
        return Err(EngineError::Other("Nothing to compress".to_string()));
    }
    if let Some(parent) = dest.parent() {
        fs::create_dir_all(parent)?;
    }

    let gz_level = GzCompression::new(level.clamp(0, 9) as u32);
    let bz_level = BzCompression::new(level.clamp(1, 9) as u32);
    let xz_level = level.clamp(0, 9) as u32;
    let zstd_level = level.clamp(1, 9);

    if format.is_single_stream() {
        let (src_path, src_name) = &sources[0];
        if sources.len() > 1 || src_path.is_dir() {
            return Err(EngineError::Other(format!(
                "{} holds a single file. Select one file, or use TAR.GZ.",
                format.label()
            )));
        }
        progress.on_progress(src_name, 0, 1);
        let mut input = BufReader::with_capacity(DEFAULT_BUFFER, File::open(src_path)?);
        let raw = BufWriter::with_capacity(DEFAULT_BUFFER, File::create(dest)?);
        match format {
            ArchiveFormat::Gzip => {
                let mut enc = GzEncoder::new(raw, gz_level);
                io::copy(&mut input, &mut enc)?;
                enc.finish()?;
            }
            ArchiveFormat::Bzip2 => {
                let mut enc = BzEncoder::new(raw, bz_level);
                io::copy(&mut input, &mut enc)?;
                enc.finish()?;
            }
            ArchiveFormat::Xz => {
                let mut enc = XzWriter::new(raw, XzOptions::with_preset(xz_level))
                    .map_err(|e| EngineError::Other(e.to_string()))?;
                io::copy(&mut input, &mut enc)?;
                enc.finish()?;
            }
            ArchiveFormat::Zstd => {
                let mut enc = ZstdEncoder::new(raw, zstd_level).map_err(EngineError::Io)?;
                io::copy(&mut input, &mut enc)?;
                enc.finish()?;
            }
            ArchiveFormat::Lz4 => {
                let mut enc = Lz4Encoder::new(raw);
                io::copy(&mut input, &mut enc)?;
                enc.finish().map_err(|e| EngineError::Other(e.to_string()))?;
            }
            _ => unreachable!(),
        }
        progress.on_progress(src_name, 1, 1);
        return Ok(());
    }

    let files = collect_files(sources, Some(dest));
    if files.is_empty() {
        return Err(EngineError::Other(
            "Nothing to compress — select at least one file or folder".to_string(),
        ));
    }
    let total_bytes: u64 = files
        .iter()
        .filter(|f| !f.is_directory)
        .map(|f| f.size)
        .sum::<u64>()
        .max(1);

    let raw = BufWriter::with_capacity(DEFAULT_BUFFER, File::create(dest)?);
    match format {
        ArchiveFormat::TarGz => {
            let enc = write_tar_entries(
                GzEncoder::new(raw, gz_level),
                &files,
                total_bytes,
                progress,
            )?;
            enc.finish()?.flush()?;
        }
        ArchiveFormat::TarBz2 => {
            let enc = write_tar_entries(
                BzEncoder::new(raw, bz_level),
                &files,
                total_bytes,
                progress,
            )?;
            enc.finish()?.flush()?;
        }
        ArchiveFormat::TarXz => {
            let enc = write_tar_entries(
                XzWriter::new(raw, XzOptions::with_preset(xz_level))
                    .map_err(|e| EngineError::Other(e.to_string()))?,
                &files,
                total_bytes,
                progress,
            )?;
            enc.finish()?.flush()?;
        }
        ArchiveFormat::TarZst => {
            let enc = write_tar_entries(
                ZstdEncoder::new(raw, zstd_level).map_err(EngineError::Io)?,
                &files,
                total_bytes,
                progress,
            )?;
            enc.finish()?.flush()?;
        }
        ArchiveFormat::TarLz4 => {
            let enc = write_tar_entries(Lz4Encoder::new(raw), &files, total_bytes, progress)?;
            enc.finish()
                .map_err(|e| EngineError::Other(e.to_string()))?
                .flush()?;
        }
        _ => {
            let mut out = write_tar_entries(raw, &files, total_bytes, progress)?;
            out.flush()?;
        }
    }
    progress.on_progress("", 100, 100);
    Ok(())
}

fn write_tar_entries<W: Write>(
    out: W,
    files: &[CollectedFile],
    total_bytes: u64,
    progress: &mut dyn ProgressReporter,
) -> EngineResult<W> {
    let mut done_bytes: u64 = 0;
    let mut builder = TarBuilder::new(out);
    builder.mode(HeaderMode::Deterministic);

    for item in files {
        if progress.is_cancelled() {
            break;
        }
        let pct = ((done_bytes.saturating_mul(100)) / total_bytes).min(100) as i32;
        progress.on_progress(&item.name, pct, 100);

        if item.is_directory {
            let mut header = Header::new_gnu();
            header.set_entry_type(tar::EntryType::Directory);
            header.set_size(0);
            header.set_mode(0o755);
            if item.modified_ms > 0 {
                header.set_mtime((item.modified_ms / 1000) as u64);
            }
            header.set_cksum();
            let dir_name = if item.name.ends_with('/') {
                item.name.clone()
            } else {
                format!("{}/", item.name)
            };
            builder.append_data(&mut header, dir_name, io::empty())?;
        } else {
            let mut header = Header::new_gnu();
            header.set_entry_type(tar::EntryType::Regular);
            header.set_size(item.size);
            header.set_mode(0o644);
            if item.modified_ms > 0 {
                header.set_mtime((item.modified_ms / 1000) as u64);
            }
            header.set_cksum();
            let file = BufReader::with_capacity(DEFAULT_BUFFER, File::open(&item.path)?);
            builder.append_data(&mut header, &item.name, file)?;
            done_bytes = done_bytes.saturating_add(item.size);
        }
    }

    Ok(builder.into_inner()?)
}
