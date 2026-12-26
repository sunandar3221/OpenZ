use crate::error::{EngineError, EngineResult};
use crate::model::{
    display_name, match_selected, normalize_entry_name, resolve_extract_target, safe_resolve,
    ArchiveNode, ProgressReporter, TargetResolution,
};
use std::fs::{self, File};
use std::io::Read;
use std::path::Path;
use unrar::error::{Code, UnrarError, When};
use unrar::Archive;

const RAR5_MAGIC: [u8; 8] = [0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00];

pub fn is_rar5(path: &Path) -> bool {
    let Ok(mut file) = File::open(path) else {
        return false;
    };
    let mut buf = [0u8; 8];
    matches!(file.read_exact(&mut buf), Ok(())) && buf == RAR5_MAGIC
}

fn map_unrar_error(err: &UnrarError, password: Option<&str>, encrypted_context: bool) -> EngineError {
    let has_pw = password.map(|s| !s.is_empty()).unwrap_or(false);
    match err.code {
        Code::MissingPassword => {
            if has_pw {
                EngineError::WrongPassword
            } else {
                EngineError::PasswordRequired
            }
        }
        Code::BadPassword => {
            if has_pw {
                EngineError::WrongPassword
            } else {
                EngineError::PasswordRequired
            }
        }
        Code::BadData => {
            if encrypted_context {
                if has_pw {
                    EngineError::WrongPassword
                } else {
                    EngineError::PasswordRequired
                }
            } else if has_pw && matches!(err.when, When::Read | When::Process) {
                EngineError::WrongPassword
            } else {
                EngineError::Other(err.to_string())
            }
        }
        _ => EngineError::Other(err.to_string()),
    }
}

fn make_archive<'a>(path: &'a Path, pw_opt: Option<&'a str>) -> EngineResult<Archive<'a>> {
    if pw_opt.is_some_and(|p| p.contains('\0')) {
        return Err(EngineError::WrongPassword);
    }
    Ok(match pw_opt {
        Some(pw) => Archive::with_password(path, pw),
        None => Archive::new(path),
    })
}

pub fn is_encrypted(path: &Path) -> bool {
    let archive = match Archive::new(path).open_for_listing() {
        Ok(a) => a,
        Err(e) => {
            return matches!(e.code, Code::MissingPassword | Code::BadPassword);
        }
    };
    if archive.has_encrypted_headers() {
        return true;
    }
    for entry in archive {
        match entry {
            Ok(h) => {
                if h.is_encrypted() {
                    return true;
                }
            }
            Err(e) => {
                if matches!(e.code, Code::MissingPassword | Code::BadPassword) {
                    return true;
                }
            }
        }
    }
    false
}

pub fn list(path: &Path, password: Option<&str>) -> EngineResult<Vec<ArchiveNode>> {
    let pw_opt = password.filter(|s| !s.is_empty());
    let archive = make_archive(path, pw_opt)?;
    let open = archive
        .open_for_listing()
        .map_err(|e| map_unrar_error(&e, pw_opt, pw_opt.is_some()))?;
    let header_enc = open.has_encrypted_headers();

    let mut nodes = Vec::new();
    for entry in open {
        let h = entry.map_err(|e| map_unrar_error(&e, pw_opt, header_enc))?;
        let full_name = h.filename.to_string_lossy().replace('\\', "/");
        nodes.push(ArchiveNode {
            name: display_name(&full_name),
            full_name,
            is_directory: h.is_directory(),
            size: h.unpacked_size as i64,
            packed_size: -1,
            encrypted: h.is_encrypted() || header_enc,
            modified: (h.file_time as i64) * 1000,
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
    let archive = make_archive(path, pw_opt)?;
    let mut cursor = archive
        .open_for_processing()
        .map_err(|e| map_unrar_error(&e, pw_opt, pw_opt.is_some()))?;
    let header_enc = cursor.has_encrypted_headers();

    let mut errors = Vec::new();
    let mut done = 0i32;

    while let Some(header) = cursor
        .read_header()
        .map_err(|e| map_unrar_error(&e, pw_opt, header_enc))?
    {
        if progress.is_cancelled() {
            break;
        }
        let name = header.entry().filename.to_string_lossy().replace('\\', "/");
        let is_dir = header.entry().is_directory();
        let entry_enc = header_enc || header.entry().is_encrypted();
        if !is_dir && entry_enc && pw_opt.is_none() {
            return Err(EngineError::PasswordRequired);
        }
        done += 1;
        progress.on_progress(&name, done, 0);

        let target = match safe_resolve(dest_dir, &name) {
            Ok(p) => p,
            Err(e) => {
                errors.push(format!("{name}: {e}"));
                cursor = header
                    .skip()
                    .map_err(|e| map_unrar_error(&e, pw_opt, entry_enc))?;
                continue;
            }
        };

        if is_dir {
            if let Err(e) = fs::create_dir_all(&target) {
                errors.push(format!("{name}: {e}"));
            }
            cursor = header
                .skip()
                .map_err(|e| map_unrar_error(&e, pw_opt, entry_enc))?;
        } else {
            let actual_target = match resolve_extract_target(target, &name, progress) {
                TargetResolution::Write(p) => p,
                TargetResolution::Skip => {
                    cursor = header
                        .skip()
                        .map_err(|e| map_unrar_error(&e, pw_opt, entry_enc))?;
                    continue;
                }
                TargetResolution::Cancel => break,
            };
            if let Some(parent) = actual_target.parent() {
                let _ = fs::create_dir_all(parent);
            }
            cursor = match header.extract_to(&actual_target) {
                Ok(next) => next,
                Err(e) => {
                    let _ = fs::remove_file(&actual_target);
                    return Err(map_unrar_error(&e, pw_opt, entry_enc));
                }
            };
        }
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
    let archive = make_archive(path, pw_opt)?;
    let mut cursor = archive
        .open_for_processing()
        .map_err(|e| map_unrar_error(&e, pw_opt, pw_opt.is_some()))?;
    let header_enc = cursor.has_encrypted_headers();

    while let Some(header) = cursor
        .read_header()
        .map_err(|e| map_unrar_error(&e, pw_opt, header_enc))?
    {
        let entry_enc = header_enc || header.entry().is_encrypted();
        let name = normalize_entry_name(&header.entry().filename.to_string_lossy());
        if name != wanted {
            cursor = header
                .skip()
                .map_err(|e| map_unrar_error(&e, pw_opt, entry_enc))?;
            continue;
        }
        if header.entry().is_directory() {
            fs::create_dir_all(dest)?;
            return Ok(true);
        }
        if entry_enc && pw_opt.is_none() {
            return Err(EngineError::PasswordRequired);
        }
        if let Some(parent) = dest.parent() {
            fs::create_dir_all(parent)?;
        }
        match header.extract_to(dest) {
            Ok(_) => return Ok(true),
            Err(e) => {
                let _ = fs::remove_file(dest);
                return Err(map_unrar_error(&e, pw_opt, entry_enc));
            }
        }
    }
    Ok(false)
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
    let archive = make_archive(path, pw_opt)?;
    let mut cursor = archive
        .open_for_processing()
        .map_err(|e| map_unrar_error(&e, pw_opt, pw_opt.is_some()))?;
    let header_enc = cursor.has_encrypted_headers();

    let mut errors = Vec::new();
    let mut done = 0i32;

    while let Some(header) = cursor
        .read_header()
        .map_err(|e| map_unrar_error(&e, pw_opt, header_enc))?
    {
        if progress.is_cancelled() {
            break;
        }
        let entry_enc = header_enc || header.entry().is_encrypted();
        let raw_name = header.entry().filename.to_string_lossy().replace('\\', "/");
        let Some(rel) = match_selected(&raw_name, inner_base, selected) else {
            cursor = header
                .skip()
                .map_err(|e| map_unrar_error(&e, pw_opt, entry_enc))?;
            continue;
        };
        let is_dir = header.entry().is_directory();
        if !is_dir && entry_enc && pw_opt.is_none() {
            return Err(EngineError::PasswordRequired);
        }
        done += 1;
        progress.on_progress(&rel, done, 0);

        let target = match safe_resolve(dest_dir, &rel) {
            Ok(p) => p,
            Err(e) => {
                errors.push(format!("{rel}: {e}"));
                cursor = header
                    .skip()
                    .map_err(|e| map_unrar_error(&e, pw_opt, entry_enc))?;
                continue;
            }
        };
        if is_dir {
            let _ = fs::create_dir_all(&target);
            cursor = header
                .skip()
                .map_err(|e| map_unrar_error(&e, pw_opt, entry_enc))?;
        } else {
            let actual_target = match resolve_extract_target(target, &rel, progress) {
                TargetResolution::Write(p) => p,
                TargetResolution::Skip => {
                    cursor = header
                        .skip()
                        .map_err(|e| map_unrar_error(&e, pw_opt, entry_enc))?;
                    continue;
                }
                TargetResolution::Cancel => break,
            };
            if let Some(parent) = actual_target.parent() {
                let _ = fs::create_dir_all(parent);
            }
            cursor = match header.extract_to(&actual_target) {
                Ok(next) => next,
                Err(e) => {
                    let _ = fs::remove_file(&actual_target);
                    return Err(map_unrar_error(&e, pw_opt, entry_enc));
                }
            };
        }
    }
    Ok(errors)
}
