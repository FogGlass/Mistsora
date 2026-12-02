//! Errors raised by the installer engine.
//!
//! Mirrors `src-setup`'s `SetupError` so the reused `platform` module compiles unchanged
//! against this crate.

use serde::Serialize;

#[derive(Debug, thiserror::Error)]
pub enum SetupError {
    #[error("{0}")]
    Message(String),

    #[error("文件系统错误：{0}")]
    Io(#[from] std::io::Error),

    #[error("安装包错误：{0}")]
    Payload(String),

    #[error("系统调用失败：{0}")]
    Shell(String),

    #[error("操作已取消")]
    Cancelled,
}

impl SetupError {
    pub fn kind(&self) -> &'static str {
        match self {
            Self::Message(_) => "message",
            Self::Io(_) => "io",
            Self::Payload(_) => "payload",
            Self::Shell(_) => "shell",
            Self::Cancelled => "cancelled",
        }
    }
}

impl Serialize for SetupError {
    fn serialize<S: serde::Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
        use serde::ser::SerializeStruct;
        let mut state = serializer.serialize_struct("SetupError", 3)?;
        state.serialize_field("kind", self.kind())?;
        state.serialize_field("message", &self.to_string())?;
        state.serialize_field("detail", &match self {
            Self::Io(error) => Some(error.to_string()),
            Self::Payload(detail) | Self::Shell(detail) => Some(detail.clone()),
            _ => None,
        })?;
        state.end()
    }
}
