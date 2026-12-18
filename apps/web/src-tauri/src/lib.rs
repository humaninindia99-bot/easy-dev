// EASY DEV desktop shell (Tauri 2).
// The UI is the shared React frontend in apps/web; it talks to the
// EASY DEV backend over HTTP/WebSocket (server URL configurable in
// Settings, default http://localhost:8000). No custom Rust commands yet —
// add them here and register them in `invoke_handler` when needed, keeping
// capabilities/default.json least-privilege.

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .run(tauri::generate_context!())
        .expect("error while running EASY DEV desktop application");
}
