use std::fmt;
use std::io;

#[derive(Debug)]
pub enum EngineError {
    PasswordRequired,
    WrongPassword,
    #[allow(dead_code)]
    UnsupportedEncryption(String),
    UnsupportedFormat(String),
    UnsafePath(String),
    Io(io::Error),
    Other(String),
}

impl fmt::Display for EngineError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            EngineError::PasswordRequired => write!(f, "Password required"),
            EngineError::WrongPassword => write!(f, "Wrong password"),
            EngineError::UnsupportedEncryption(msg) => write!(f, "{msg}"),
            EngineError::UnsupportedFormat(msg) => write!(f, "{msg}"),
            EngineError::UnsafePath(msg) => write!(f, "{msg}"),
            EngineError::Io(err) => write!(f, "{err}"),
            EngineError::Other(msg) => write!(f, "{msg}"),
        }
    }
}

impl std::error::Error for EngineError {}

impl From<io::Error> for EngineError {
    fn from(err: io::Error) -> Self {
        EngineError::Io(err)
    }
}

pub type EngineResult<T> = Result<T, EngineError>;

pub fn is_password_error_text(text: &str) -> bool {
    let lower = text.to_lowercase();
    lower.contains("password")
        || lower.contains("encrypt")
        || lower.contains("wrong")
        || lower.contains("badmac")
        || lower.contains("mac")
}

pub fn is_corrupt_or_decompress_text(text: &str) -> bool {
    let lower = text.to_lowercase();
    lower.contains("compress")
        || lower.contains("corrupt")
        || lower.contains("crc")
        || lower.contains("checksum")
        || lower.contains("lzma")
        || lower.contains("inflate")
        || lower.contains("deflate")
        || lower.contains("invalid")
        || lower.contains("unexpected")
        || lower.contains("header")
        || lower.contains("bad")
        || lower.contains("eof")
        || lower.contains("decrypt")
        || lower.contains("buffer")
        || lower.contains("authentication")
        || lower.contains("hmac")
        || lower.contains("failed to fill")
        || lower.contains("data error")
        || lower.contains("padding")
}
