//! Event egress shared by the Tauri host and the headless backend.
//!
//! The downloader and the logger publish JSON values; the host decides how to
//! deliver them (Tauri `emit`, NDJSON on stdout, a test collector, …).

use serde_json::Value;

/// A destination for backend events.
///
/// Implementations must be cheap to call from worker threads and must not block
/// for long: progress events are emitted at roughly five per second per task.
pub trait EventSink: Send + Sync {
    fn emit(&self, event: &str, payload: Value);
}
