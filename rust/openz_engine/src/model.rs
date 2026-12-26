use crate::error::{EngineError, EngineResult};
use std::fs;
use std::path::{Path, PathBuf};
use std::time::UNIX_EPOCH;

pub const DEFAULT_BUFFER: usize = 128 * 1024;
pub const MAX_PROBE: u64 = 64 * 1024 * 1024;

#[derive(Debug, Clone)]
pub struct ArchiveNode {
    pub name: String,
    pub full_name: String,
    pub is_directory: bool,
    pub size: i64,
    pub packed_size: i64,
    pub encrypted: bool,
    pub modified: i64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ArchiveFormat {
    Zip,
    SevenZip,
    Tar,
    TarGz,
    TarBz2,
    TarXz,
    TarZst,
    TarLz4,
    Gzip,
    Bzip2,
    Xz,
    Zstd,
    Lz4,
    Rar,
}

impl ArchiveFormat {
    pub fn parse(id: &str) -> EngineResult<Self> {
        match id {
            "ZIP" => Ok(ArchiveFormat::Zip),
            "SEVEN_ZIP" => Ok(ArchiveFormat::SevenZip),
            "TAR" => Ok(ArchiveFormat::Tar),
            "TAR_GZ" => Ok(ArchiveFormat::TarGz),
            "TAR_BZ2" => Ok(ArchiveFormat::TarBz2),
            "TAR_XZ" => Ok(ArchiveFormat::TarXz),
            "TAR_ZST" => Ok(ArchiveFormat::TarZst),
            "TAR_LZ4" => Ok(ArchiveFormat::TarLz4),
            "GZIP" => Ok(ArchiveFormat::Gzip),
            "BZIP2" => Ok(ArchiveFormat::Bzip2),
            "XZ" => Ok(ArchiveFormat::Xz),
            "ZSTD" => Ok(ArchiveFormat::Zstd),
            "LZ4" => Ok(ArchiveFormat::Lz4),
            "RAR" => Ok(ArchiveFormat::Rar),
            other => Err(EngineError::UnsupportedFormat(format!(
                "{other} creation is not supported by OpenZ yet"
            ))),
        }
    }

    pub fn is_single_stream(self) -> bool {
        matches!(
            self,
            ArchiveFormat::Gzip
                | ArchiveFormat::Bzip2
                | ArchiveFormat::Xz
                | ArchiveFormat::Zstd
                | ArchiveFormat::Lz4
        )
    }

    pub fn extension(self) -> &'static str {
        match self {
            ArchiveFormat::Zip => "zip",
            ArchiveFormat::SevenZip => "7z",
            ArchiveFormat::Tar => "tar",
            ArchiveFormat::TarGz => "tar.gz",
            ArchiveFormat::TarBz2 => "tar.bz2",
            ArchiveFormat::TarXz => "tar.xz",
            ArchiveFormat::TarZst => "tar.zst",
            ArchiveFormat::TarLz4 => "tar.lz4",
            ArchiveFormat::Gzip => "gz",
            ArchiveFormat::Bzip2 => "bz2",
            ArchiveFormat::Xz => "xz",
            ArchiveFormat::Zstd => "zst",
            ArchiveFormat::Lz4 => "lz4",
            ArchiveFormat::Rar => "rar",
        }
    }

    pub fn label(self) -> &'static str {
        match self {
            ArchiveFormat::Zip => "ZIP",
            ArchiveFormat::SevenZip => "7Z",
            ArchiveFormat::Tar => "TAR",
            ArchiveFormat::TarGz => "TAR.GZ",
            ArchiveFormat::TarBz2 => "TAR.BZ2",
            ArchiveFormat::TarXz => "TAR.XZ",
            ArchiveFormat::TarZst => "TAR.ZST",
            ArchiveFormat::TarLz4 => "TAR.LZ4",
            ArchiveFormat::Gzip => "GZ",
            ArchiveFormat::Bzip2 => "BZ2",
            ArchiveFormat::Xz => "XZ",
            ArchiveFormat::Zstd => "ZST",
            ArchiveFormat::Lz4 => "LZ4",
            ArchiveFormat::Rar => "RAR",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ConflictAction {
    Overwrite = 0,
    Skip = 1,
    KeepBoth = 2,
    Cancel = 3,
}

pub enum TargetResolution {
    Write(PathBuf),
    Skip,
    Cancel,
}

pub trait ProgressReporter {
    fn on_progress(&mut self, detail: &str, current: i32, total: i32);
    fn is_cancelled(&mut self) -> bool;
    fn on_conflict(&mut self, _name: &str, _is_dir: bool) -> ConflictAction {
        ConflictAction::Overwrite
    }
}

#[cfg(test)]
pub struct NoopProgress;

#[cfg(test)]
impl ProgressReporter for NoopProgress {
    fn on_progress(&mut self, _detail: &str, _current: i32, _total: i32) {}
    fn is_cancelled(&mut self) -> bool {
        false
    }
}

/// Normalizes `\` -> `/`, trims leading `/`, rejects NUL bytes, Windows drive prefixes, and `..` traversal segments (zip-slip).
pub fn safe_resolve(root: &Path, entry_name: &str) -> EngineResult<PathBuf> {
    if entry_name.contains('\0') {
        return Err(EngineError::UnsafePath("Unsafe path".to_string()));
    }
    let cleaned = entry_name.replace('\\', "/");
    let mut trimmed = cleaned.trim_start_matches('/');
    // Strip Windows drive prefix like "C:/" or reject "C:"
    let bytes = trimmed.as_bytes();
    if bytes.len() >= 2 && bytes[0].is_ascii_alphabetic() && bytes[1] == b':' {
        trimmed = trimmed[2..].trim_start_matches('/');
    }
    let mut target = root.to_path_buf();
    for part in trimmed.split('/') {
        if part.is_empty() || part == "." {
            continue;
        }
        if part == ".." {
            return Err(EngineError::UnsafePath("Unsafe path".to_string()));
        }
        target.push(part);
    }
    if !target.starts_with(root) && target != root {
        return Err(EngineError::UnsafePath("Unsafe path".to_string()));
    }
    Ok(target)
}

pub fn normalize_entry_name(name: &str) -> String {
    let cleaned = name.replace('\\', "/");
    cleaned
        .split('/')
        .filter(|part| !part.is_empty() && *part != ".")
        .collect::<Vec<_>>()
        .join("/")
}

const COMPOUND_EXTS: &[&str] = &[
    ".tar.gz", ".tar.bz2", ".tar.xz", ".tar.zst", ".tar.lz4",
];

fn split_name_ext(name: &str) -> (&str, &str) {
    let lower = name.to_ascii_lowercase();
    for ext in COMPOUND_EXTS {
        if lower.ends_with(ext) && name.len() > ext.len() {
            let cut = name.len() - ext.len();
            if name.is_char_boundary(cut) {
                return (&name[..cut], &name[cut..]);
            }
        }
    }
    if let Some(dot) = name.rfind('.') {
        if dot > 0 {
            return (&name[..dot], &name[dot..]);
        }
    }
    (name, "")
}

pub fn unique_path(path: &Path) -> PathBuf {
    if !path.exists() {
        return path.to_path_buf();
    }
    let parent = path.parent().unwrap_or_else(|| Path::new("."));
    let file_name = path
        .file_name()
        .and_then(|n| n.to_str())
        .unwrap_or("file");
    let (base, ext) = split_name_ext(file_name);
    let mut i = 1u64;
    loop {
        let candidate = parent.join(format!("{base} ({i}){ext}"));
        if !candidate.exists() {
            return candidate;
        }
        i += 1;
    }
}

pub fn resolve_extract_target(
    target: PathBuf,
    display_name: &str,
    progress: &mut dyn ProgressReporter,
) -> TargetResolution {
    if !target.exists() {
        return TargetResolution::Write(target);
    }
    match progress.on_conflict(display_name, false) {
        ConflictAction::Overwrite => {
            if target.is_dir() {
                let _ = fs::remove_dir_all(&target);
            } else if target.exists() {
                let _ = fs::remove_file(&target);
            }
            TargetResolution::Write(target)
        }
        ConflictAction::Skip => TargetResolution::Skip,
        ConflictAction::KeepBoth => TargetResolution::Write(unique_path(&target)),
        ConflictAction::Cancel => TargetResolution::Cancel,
    }
}

pub fn display_name(full_name: &str) -> String {
    let norm = full_name.replace('\\', "/");
    let trimmed = norm.trim_end_matches('/');
    trimmed
        .rsplit('/')
        .next()
        .unwrap_or(trimmed)
        .to_string()
}

pub fn match_selected(
    raw_name: &str,
    inner_base: &str,
    selected: &[(String, bool)],
) -> Option<String> {
    let norm_base = normalize_entry_name(inner_base);
    let base_prefix = if norm_base.is_empty() {
        String::new()
    } else {
        format!("{norm_base}/")
    };

    let cleaned = normalize_entry_name(raw_name);
    if cleaned.is_empty() {
        return None;
    }

    let matched = selected.iter().any(|(sel_path, is_dir)| {
        let norm_sel = normalize_entry_name(sel_path);
        if norm_sel.is_empty() {
            return false;
        }
        if *is_dir {
            cleaned == norm_sel || cleaned.starts_with(&format!("{norm_sel}/"))
        } else {
            cleaned == norm_sel
        }
    });
    if !matched {
        return None;
    }

    let rel = if !base_prefix.is_empty() && cleaned.starts_with(&base_prefix) {
        &cleaned[base_prefix.len()..]
    } else {
        cleaned.as_str()
    };
    if rel.is_empty() {
        None
    } else {
        Some(rel.to_string())
    }
}

#[derive(Debug, Clone)]
pub struct CollectedFile {
    pub path: PathBuf,
    pub name: String,
    pub is_directory: bool,
    pub size: u64,
    pub modified_ms: i64,
}

pub fn collect_files(
    sources: &[(PathBuf, String)],
    exclude: Option<&Path>,
) -> Vec<CollectedFile> {
    let mut out = Vec::new();
    for (path, name) in sources {
        collect_one(path, name, &mut out, exclude);
    }
    out
}

fn collect_one(
    path: &Path,
    name: &str,
    out: &mut Vec<CollectedFile>,
    exclude: Option<&Path>,
) {
    if let Some(ex) = exclude {
        if path == ex {
            return;
        }
    }
    let meta = fs::metadata(path).ok();
    let is_dir = meta.as_ref().map(|m| m.is_dir()).unwrap_or(false);
    let size = if is_dir {
        0
    } else {
        meta.as_ref().map(|m| m.len()).unwrap_or(0)
    };
    let modified_ms = meta
        .as_ref()
        .and_then(|m| m.modified().ok())
        .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0);

    out.push(CollectedFile {
        path: path.to_path_buf(),
        name: name.to_string(),
        is_directory: is_dir,
        size,
        modified_ms,
    });

    if is_dir {
        if let Ok(rd) = fs::read_dir(path) {
            let mut children: Vec<(String, PathBuf)> = rd
                .filter_map(|e| e.ok())
                .map(|e| (e.file_name().to_string_lossy().into_owned(), e.path()))
                .collect();
            children.sort_by(|a, b| a.0.cmp(&b.0));
            for (child_name, child_path) in children {
                let next_name = format!("{name}/{child_name}");
                collect_one(&child_path, &next_name, out, exclude);
            }
        }
    }
}

pub fn set_mtime(path: &Path, millis: i64) {
    if millis > 0 {
        let time = UNIX_EPOCH + std::time::Duration::from_millis(millis as u64);
        if let Ok(f) = fs::File::options().write(true).open(path) {
            let _ = f.set_modified(time);
        }
    }
}

/// Big-endian binary encoder for `Vec<ArchiveNode>`.
pub fn encode_nodes(nodes: &[ArchiveNode]) -> Vec<u8> {
    let mut buf = Vec::with_capacity(4 + nodes.len() * 64);
    buf.extend_from_slice(&(nodes.len() as u32).to_be_bytes());
    for n in nodes {
        write_str(&mut buf, &n.name);
        write_str(&mut buf, &n.full_name);
        buf.push(if n.is_directory { 1 } else { 0 });
        buf.extend_from_slice(&n.size.to_be_bytes());
        buf.extend_from_slice(&n.packed_size.to_be_bytes());
        buf.push(if n.encrypted { 1 } else { 0 });
        buf.extend_from_slice(&n.modified.to_be_bytes());
    }
    buf
}

/// Big-endian binary encoder for `Vec<String>`.
pub fn encode_strings(items: &[String]) -> Vec<u8> {
    let mut buf = Vec::with_capacity(4 + items.len() * 32);
    buf.extend_from_slice(&(items.len() as u32).to_be_bytes());
    for s in items {
        write_str(&mut buf, s);
    }
    buf
}

fn write_str(buf: &mut Vec<u8>, s: &str) {
    let bytes = s.as_bytes();
    buf.extend_from_slice(&(bytes.len() as u32).to_be_bytes());
    buf.extend_from_slice(bytes);
}
