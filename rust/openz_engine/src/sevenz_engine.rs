use crate::error::{
    is_corrupt_or_decompress_text, is_password_error_text, EngineError, EngineResult,
};
use crate::model::{
    collect_files, display_name, match_selected, normalize_entry_name, resolve_extract_target,
    safe_resolve, set_mtime, ArchiveNode, ProgressReporter, TargetResolution, DEFAULT_BUFFER,
};
use sevenz_rust2::encoder_options::{AesEncoderOptions, Lzma2Options};
use sevenz_rust2::{
    Archive, ArchiveEntry, ArchiveReader, ArchiveWriter, BlockDecoder, Error as SevenZError,
    NtTime, Password,
};
use std::collections::{BTreeSet, HashMap};
use std::fs::{self, File};
use std::io::{self, BufReader, BufWriter, Read, Write};
use std::path::{Path, PathBuf};

const ID_AES256SHA256: &[u8] = &[0x06, 0xF1, 0x07, 0x01];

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

fn map_7z_err(err: &SevenZError, password: Option<&str>, encrypted_context: bool) -> EngineError {
    let has_pw = password.map(|s| !s.is_empty()).unwrap_or(false);
    match err {
        SevenZError::PasswordRequired | SevenZError::MaybeBadPassword(_) => {
            if has_pw {
                EngineError::WrongPassword
            } else {
                EngineError::PasswordRequired
            }
        }
        SevenZError::ChecksumVerificationFailed
        | SevenZError::NextHeaderCrcMismatch
        | SevenZError::BadTerminatedHeader(_)
        | SevenZError::BadTerminatedStreamsInfo(_)
        | SevenZError::BadTerminatedPackInfo(_)
        | SevenZError::BadTerminatedUnpackInfo
        | SevenZError::BadTerminatedSubStreamsInfo => {
            if has_pw {
                EngineError::WrongPassword
            } else if encrypted_context {
                EngineError::PasswordRequired
            } else {
                EngineError::Other(err.to_string())
            }
        }
        SevenZError::Io(io_err, _) => {
            let msg = io_err.to_string();
            if (has_pw || encrypted_context)
                && (matches!(
                    io_err.kind(),
                    io::ErrorKind::InvalidData
                        | io::ErrorKind::UnexpectedEof
                        | io::ErrorKind::Other
                ) || is_password_error_text(&msg)
                    || is_corrupt_or_decompress_text(&msg))
            {
                if has_pw {
                    EngineError::WrongPassword
                } else {
                    EngineError::PasswordRequired
                }
            } else {
                EngineError::Other(msg)
            }
        }
        other => map_7z_error(&other.to_string(), password),
    }
}

fn nt_to_millis(t: NtTime) -> i64 {
    std::time::SystemTime::from(t)
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

fn block_is_encrypted(archive: &Archive, block_index: usize) -> bool {
    archive
        .blocks
        .get(block_index)
        .map(|block| {
            block
                .coders
                .iter()
                .any(|c| c.encoder_method_id() == ID_AES256SHA256)
        })
        .unwrap_or(false)
}

fn entry_is_encrypted(archive: &Archive, entry_index: usize) -> bool {
    if let Some(Some(block_idx)) = archive.stream_map.file_block_index.get(entry_index) {
        return block_is_encrypted(archive, *block_idx);
    }
    false
}

enum EntryIoErr {
    Read(io::Error),
    Write(io::Error),
}

fn drain_reader(
    r: &mut dyn Read,
    buf: &mut [u8],
    mut progress: Option<&mut dyn ProgressReporter>,
) -> io::Result<bool> {
    loop {
        if let Some(p) = progress.as_deref_mut() {
            if p.is_cancelled() {
                return Ok(false);
            }
        }
        let n = r.read(buf)?;
        if n == 0 {
            return Ok(true);
        }
    }
}

pub fn is_encrypted(path: &Path) -> bool {
    let Ok(file) = File::open(path) else {
        return false;
    };
    let mut reader = BufReader::new(file);
    match Archive::read(&mut reader, &Password::empty()) {
        Err(SevenZError::PasswordRequired | SevenZError::MaybeBadPassword(_)) => true,
        Err(_) => false,
        Ok(archive) => archive.blocks.iter().any(|block| {
            block
                .coders
                .iter()
                .any(|c| c.encoder_method_id() == ID_AES256SHA256)
        }),
    }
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
    let reader = ArchiveReader::open(path, pw)
        .map_err(|e| map_7z_err(&e, pw_opt, pw_opt.is_some()))?;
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
    let pw_opt = password.filter(|s| !s.is_empty());
    let pw = match pw_opt {
        Some(p) => Password::from(p),
        None => Password::empty(),
    };
    let mut file = BufReader::new(File::open(path)?);
    let archive = Archive::read(&mut file, &pw)
        .map_err(|e| map_7z_err(&e, pw_opt, pw_opt.is_some()))?;

    let any_encrypted = (0..archive.blocks.len()).any(|bi| block_is_encrypted(&archive, bi));
    if any_encrypted && pw_opt.is_none() {
        return Err(EngineError::PasswordRequired);
    }

    fs::create_dir_all(dest_dir)?;
    let total_bytes: u64 = archive.files.iter().map(|e| e.size()).sum::<u64>().max(1);
    let mut done_bytes: u64 = 0;
    let mut last_pct: i32 = -1;
    let mut errors = Vec::new();
    let mut fatal_err: Option<EngineError> = None;
    let mut cancelled = false;
    let mut buf = vec![0u8; DEFAULT_BUFFER];

    if archive.files.is_empty() {
        progress.on_progress("", 100, 100);
    }

    for block_index in 0..archive.blocks.len() {
        if cancelled || progress.is_cancelled() {
            cancelled = true;
            break;
        }
        let block_enc = block_is_encrypted(&archive, block_index);
        let block_dec = BlockDecoder::new(1, block_index, &archive, &pw, &mut file);
        let block_res = block_dec.for_each_entries(&mut |entry, r| {
            if progress.is_cancelled() {
                cancelled = true;
                return Ok(false);
            }
            let name = entry.name().to_string();
            let pct = ((done_bytes.saturating_mul(100)) / total_bytes).min(100) as i32;
            if pct != last_pct {
                last_pct = pct;
                progress.on_progress(&name, pct, 100);
            }

            let target = match safe_resolve(dest_dir, &name) {
                Ok(p) => p,
                Err(e) => {
                    errors.push(format!("{name}: {e}"));
                    if !drain_reader(r, &mut buf, Some(progress))? {
                        cancelled = true;
                        return Ok(false);
                    }
                    return Ok(true);
                }
            };

            if entry.is_directory() {
                if let Err(e) = fs::create_dir_all(&target) {
                    errors.push(format!("{name}: {e}"));
                }
                return Ok(true);
            }

            let actual_target = match resolve_extract_target(target, &name, progress) {
                TargetResolution::Write(p) => p,
                TargetResolution::Skip => {
                    done_bytes = done_bytes.saturating_add(entry.size());
                    if !drain_reader(r, &mut buf, Some(progress))? {
                        cancelled = true;
                        return Ok(false);
                    }
                    return Ok(true);
                }
                TargetResolution::Cancel => {
                    cancelled = true;
                    return Ok(false);
                }
            };

            if let Some(parent) = actual_target.parent() {
                let _ = fs::create_dir_all(parent);
            }

            let mut cancelled_mid_file = false;
            let write_res: Result<(), EntryIoErr> = (|| {
                let out_file = File::create(&actual_target).map_err(EntryIoErr::Write)?;
                let mut writer = BufWriter::with_capacity(DEFAULT_BUFFER, out_file);
                loop {
                    if progress.is_cancelled() {
                        cancelled_mid_file = true;
                        break;
                    }
                    let n = r.read(&mut buf).map_err(EntryIoErr::Read)?;
                    if n == 0 {
                        break;
                    }
                    writer.write_all(&buf[..n]).map_err(EntryIoErr::Write)?;
                    done_bytes = done_bytes.saturating_add(n as u64);
                    let pct = ((done_bytes.saturating_mul(100)) / total_bytes).min(100) as i32;
                    if pct != last_pct {
                        last_pct = pct;
                        progress.on_progress(&name, pct, 100);
                    }
                }
                if !cancelled_mid_file {
                    writer.flush().map_err(EntryIoErr::Write)?;
                }
                Ok(())
            })();

            if cancelled_mid_file {
                let _ = fs::remove_file(&actual_target);
                cancelled = true;
                return Ok(false);
            }

            match write_res {
                Ok(()) => {
                    if entry.has_last_modified_date {
                        set_mtime(&actual_target, nt_to_millis(entry.last_modified_date()));
                    }
                }
                Err(EntryIoErr::Read(e)) => {
                    let _ = fs::remove_file(&actual_target);
                    if block_enc || pw_opt.is_some() {
                        let mapped = if pw_opt.is_some() {
                            EngineError::WrongPassword
                        } else {
                            EngineError::PasswordRequired
                        };
                        fatal_err = Some(mapped);
                        return Ok(false);
                    }
                    errors.push(format!("{name}: {e}"));
                }
                Err(EntryIoErr::Write(e)) => {
                    let _ = fs::remove_file(&actual_target);
                    errors.push(format!("{name}: {e}"));
                    // Keep solid stream aligned for remaining entries in this block.
                    if let Ok(false) = drain_reader(r, &mut buf, Some(progress)) {
                        cancelled = true;
                        return Ok(false);
                    }
                }
            }
            Ok(true)
        });

        if let Some(err) = fatal_err.take() {
            return Err(err);
        }
        if let Err(e) = block_res {
            return Err(map_7z_err(&e, pw_opt, block_enc));
        }
        if cancelled {
            break;
        }
    }

    // Handle directories and empty files (no block associated).
    if !cancelled {
        for (file_index, entry) in archive.files.iter().enumerate() {
            if progress.is_cancelled() {
                cancelled = true;
                break;
            }
            if archive
                .stream_map
                .file_block_index
                .get(file_index)
                .and_then(|o| *o)
                .is_some()
            {
                continue;
            }
            let name = entry.name().to_string();
            let target = match safe_resolve(dest_dir, &name) {
                Ok(p) => p,
                Err(e) => {
                    errors.push(format!("{name}: {e}"));
                    continue;
                }
            };
            if entry.is_directory() {
                if let Err(e) = fs::create_dir_all(&target) {
                    errors.push(format!("{name}: {e}"));
                }
            } else {
                let actual_target = match resolve_extract_target(target, &name, progress) {
                    TargetResolution::Write(p) => p,
                    TargetResolution::Skip => continue,
                    TargetResolution::Cancel => {
                        cancelled = true;
                        break;
                    }
                };
                if let Some(parent) = actual_target.parent() {
                    let _ = fs::create_dir_all(parent);
                }
                if let Err(e) = File::create(&actual_target) {
                    errors.push(format!("{name}: {e}"));
                } else if entry.has_last_modified_date {
                    set_mtime(&actual_target, nt_to_millis(entry.last_modified_date()));
                }
            }
        }
    }

    if !cancelled {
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
    let pw_opt = password.filter(|s| !s.is_empty());
    let pw = match pw_opt {
        Some(p) => Password::from(p),
        None => Password::empty(),
    };
    let mut file = BufReader::new(File::open(path)?);
    let archive = Archive::read(&mut file, &pw)
        .map_err(|e| map_7z_err(&e, pw_opt, pw_opt.is_some()))?;

    let mut matched_idx: Option<usize> = None;
    for (idx, entry) in archive.files.iter().enumerate() {
        if normalize_entry_name(entry.name()) == wanted {
            matched_idx = Some(idx);
            break;
        }
    }
    let Some(file_idx) = matched_idx else {
        return Ok(false);
    };

    let target_entry = &archive.files[file_idx];
    if target_entry.is_directory() {
        fs::create_dir_all(dest)?;
        return Ok(true);
    }

    let block_opt = archive
        .stream_map
        .file_block_index
        .get(file_idx)
        .and_then(|o| *o);
    let Some(block_index) = block_opt else {
        // Empty file with no block stream.
        if let Some(parent) = dest.parent() {
            fs::create_dir_all(parent)?;
        }
        File::create(dest)?;
        return Ok(true);
    };

    let block_enc = block_is_encrypted(&archive, block_index);
    if block_enc && pw_opt.is_none() {
        return Err(EngineError::PasswordRequired);
    }

    let mut found = false;
    let mut fatal_err: Option<EngineError> = None;
    let mut buf = vec![0u8; DEFAULT_BUFFER];

    let block_dec = BlockDecoder::new(1, block_index, &archive, &pw, &mut file);
    let res = block_dec.for_each_entries(&mut |entry, r| {
        if normalize_entry_name(entry.name()) != wanted {
            // Must drain preceding entries in solid blocks so the stream cursor stays aligned.
            if let Err(e) = drain_reader(r, &mut buf, None) {
                fatal_err = Some(if block_enc || pw_opt.is_some() {
                    if pw_opt.is_some() {
                        EngineError::WrongPassword
                    } else {
                        EngineError::PasswordRequired
                    }
                } else {
                    EngineError::Io(e)
                });
                return Ok(false);
            }
            return Ok(true);
        }
        found = true;
        if let Some(parent) = dest.parent() {
            let _ = fs::create_dir_all(parent);
        }
        let write_res: Result<(), EntryIoErr> = (|| {
            let mut writer = BufWriter::with_capacity(
                DEFAULT_BUFFER,
                File::create(dest).map_err(EntryIoErr::Write)?,
            );
            loop {
                let n = r.read(&mut buf).map_err(EntryIoErr::Read)?;
                if n == 0 {
                    break;
                }
                writer.write_all(&buf[..n]).map_err(EntryIoErr::Write)?;
            }
            writer.flush().map_err(EntryIoErr::Write)?;
            Ok(())
        })();
        match write_res {
            Ok(()) => {}
            Err(EntryIoErr::Read(e)) => {
                let _ = fs::remove_file(dest);
                fatal_err = Some(if block_enc || pw_opt.is_some() {
                    if pw_opt.is_some() {
                        EngineError::WrongPassword
                    } else {
                        EngineError::PasswordRequired
                    }
                } else {
                    EngineError::Io(e)
                });
            }
            Err(EntryIoErr::Write(e)) => {
                let _ = fs::remove_file(dest);
                fatal_err = Some(EngineError::Io(e));
            }
        }
        Ok(false)
    });

    if let Some(err) = fatal_err {
        return Err(err);
    }
    if let Err(e) = res {
        return Err(map_7z_err(&e, pw_opt, block_enc));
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
    let pw_opt = password.filter(|s| !s.is_empty());
    let pw = match pw_opt {
        Some(p) => Password::from(p),
        None => Password::empty(),
    };
    let mut file = BufReader::new(File::open(path)?);
    let archive = Archive::read(&mut file, &pw)
        .map_err(|e| map_7z_err(&e, pw_opt, pw_opt.is_some()))?;

    let mut needed_blocks = BTreeSet::new();
    let mut matched_by_name: HashMap<String, String> = HashMap::new();
    let mut empty_matches: Vec<(String, bool, i64)> = Vec::new();
    let mut total_bytes: u64 = 0;

    for (idx, entry) in archive.files.iter().enumerate() {
        let Some(rel) = match_selected(entry.name(), inner_base, selected) else {
            continue;
        };
        let block_opt = archive
            .stream_map
            .file_block_index
            .get(idx)
            .and_then(|o| *o);
        match block_opt {
            Some(bi) => {
                needed_blocks.insert(bi);
                matched_by_name.insert(normalize_entry_name(entry.name()), rel);
                total_bytes = total_bytes.saturating_add(entry.size());
            }
            None => {
                let mtime = if entry.has_last_modified_date {
                    nt_to_millis(entry.last_modified_date())
                } else {
                    0
                };
                empty_matches.push((rel, entry.is_directory(), mtime));
            }
        }
    }

    let any_needed_enc = needed_blocks
        .iter()
        .any(|bi| block_is_encrypted(&archive, *bi));
    if any_needed_enc && pw_opt.is_none() {
        return Err(EngineError::PasswordRequired);
    }

    fs::create_dir_all(dest_dir)?;
    let total_bytes = total_bytes.max(1);
    let mut done_bytes: u64 = 0;
    let mut last_pct: i32 = -1;
    let mut errors = Vec::new();
    let mut fatal_err: Option<EngineError> = None;
    let mut cancelled = false;
    let mut buf = vec![0u8; DEFAULT_BUFFER];

    for block_index in needed_blocks {
        if cancelled || progress.is_cancelled() {
            cancelled = true;
            break;
        }
        let block_enc = block_is_encrypted(&archive, block_index);
        let block_dec = BlockDecoder::new(1, block_index, &archive, &pw, &mut file);
        let block_res = block_dec.for_each_entries(&mut |entry, r| {
            if progress.is_cancelled() {
                cancelled = true;
                return Ok(false);
            }
            let norm = normalize_entry_name(entry.name());
            let Some(rel) = matched_by_name.get(&norm).cloned() else {
                // Drain non-matching entry so subsequent entries in a solid block stay aligned.
                if let Err(e) = drain_reader(r, &mut buf, Some(progress)) {
                    fatal_err = Some(if block_enc || pw_opt.is_some() {
                        if pw_opt.is_some() {
                            EngineError::WrongPassword
                        } else {
                            EngineError::PasswordRequired
                        }
                    } else {
                        EngineError::Io(e)
                    });
                    return Ok(false);
                }
                return Ok(true);
            };
            let pct = ((done_bytes.saturating_mul(100)) / total_bytes).min(100) as i32;
            if pct != last_pct {
                last_pct = pct;
                progress.on_progress(&rel, pct, 100);
            }

            let target = match safe_resolve(dest_dir, &rel) {
                Ok(p) => p,
                Err(e) => {
                    errors.push(format!("{rel}: {e}"));
                    if let Ok(false) = drain_reader(r, &mut buf, Some(progress)) {
                        cancelled = true;
                        return Ok(false);
                    }
                    return Ok(true);
                }
            };
            if entry.is_directory() {
                let _ = fs::create_dir_all(&target);
                return Ok(true);
            }

            let actual_target = match resolve_extract_target(target, &rel, progress) {
                TargetResolution::Write(p) => p,
                TargetResolution::Skip => {
                    done_bytes = done_bytes.saturating_add(entry.size());
                    if let Ok(false) = drain_reader(r, &mut buf, Some(progress)) {
                        cancelled = true;
                        return Ok(false);
                    }
                    return Ok(true);
                }
                TargetResolution::Cancel => {
                    cancelled = true;
                    return Ok(false);
                }
            };

            if let Some(parent) = actual_target.parent() {
                let _ = fs::create_dir_all(parent);
            }

            let mut cancelled_mid_file = false;
            let write_res: Result<(), EntryIoErr> = (|| {
                let mut writer = BufWriter::with_capacity(
                    DEFAULT_BUFFER,
                    File::create(&actual_target).map_err(EntryIoErr::Write)?,
                );
                loop {
                    if progress.is_cancelled() {
                        cancelled_mid_file = true;
                        break;
                    }
                    let n = r.read(&mut buf).map_err(EntryIoErr::Read)?;
                    if n == 0 {
                        break;
                    }
                    writer.write_all(&buf[..n]).map_err(EntryIoErr::Write)?;
                    done_bytes = done_bytes.saturating_add(n as u64);
                    let pct = ((done_bytes.saturating_mul(100)) / total_bytes).min(100) as i32;
                    if pct != last_pct {
                        last_pct = pct;
                        progress.on_progress(&rel, pct, 100);
                    }
                }
                if !cancelled_mid_file {
                    writer.flush().map_err(EntryIoErr::Write)?;
                }
                Ok(())
            })();

            if cancelled_mid_file {
                let _ = fs::remove_file(&actual_target);
                cancelled = true;
                return Ok(false);
            }

            match write_res {
                Ok(()) => {
                    if entry.has_last_modified_date {
                        set_mtime(&actual_target, nt_to_millis(entry.last_modified_date()));
                    }
                }
                Err(EntryIoErr::Read(e)) => {
                    let _ = fs::remove_file(&actual_target);
                    if block_enc || pw_opt.is_some() {
                        fatal_err = Some(if pw_opt.is_some() {
                            EngineError::WrongPassword
                        } else {
                            EngineError::PasswordRequired
                        });
                        return Ok(false);
                    }
                    errors.push(format!("{rel}: {e}"));
                }
                Err(EntryIoErr::Write(e)) => {
                    let _ = fs::remove_file(&actual_target);
                    errors.push(format!("{rel}: {e}"));
                    if let Ok(false) = drain_reader(r, &mut buf, Some(progress)) {
                        cancelled = true;
                        return Ok(false);
                    }
                }
            }
            Ok(true)
        });

        if let Some(err) = fatal_err.take() {
            return Err(err);
        }
        if let Err(e) = block_res {
            return Err(map_7z_err(&e, pw_opt, block_enc));
        }
        if cancelled {
            break;
        }
    }

    if !cancelled {
        for (rel, is_dir, mtime) in empty_matches {
            if progress.is_cancelled() {
                break;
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
            } else {
                let actual_target = match resolve_extract_target(target, &rel, progress) {
                    TargetResolution::Write(p) => p,
                    TargetResolution::Skip => continue,
                    TargetResolution::Cancel => break,
                };
                if let Some(parent) = actual_target.parent() {
                    let _ = fs::create_dir_all(parent);
                }
                if let Err(e) = File::create(&actual_target) {
                    errors.push(format!("{rel}: {e}"));
                } else {
                    set_mtime(&actual_target, mtime);
                }
            }
        }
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
