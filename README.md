# Android-Root--Runixlabs

> Adaptive Android orchestrator bridging Shizuku, Magisk/KernelSU/APatch, Termux, and a hardened MCP Hub with safety guards, live telemetry, and local AI diagnostics.

**Android-Root--Runixlabs** is a Jetpack Compose Android engineering platform for power users, developers, and rooted-device administrators. It unifies unprivileged Binder orchestration (**Shizuku**), multi-backend root management (**Magisk**, **KernelSU**, and **APatch**), **Termux** automation, adaptive hardware/DeX tuning, local LLM diagnostics, and an embedded, security-hardened **Model Context Protocol (MCP)** server into a single Material 3 interface.

---

## Core Capabilities

### 1. Multi-Backend Privilege Orchestration
- **Shizuku Integration (`com.example.shizuku`)**: Direct Binder user-service client (`ShizukuUserServiceClient`, `EdgeShellUserService`), ADB mDNS pairing discovery (`AdbMdnsDiscovery`), connection watchdog (`ShizukuWatchdog`), streaming command runner (`StreamingShellRunner`), and command risk guardrails (`ShellSafetyGuard`).
- **Unified Root Abstraction (`RootBackend`)**: Detects and dispatches commands across **Magisk**, **KernelSU**, and **APatch**, with graceful non-root / sandbox fallback when elevated privileges are unavailable.
- **Termux Automation (`TermuxBridge`)**: Dispatches shell tasks and boot hooks (`~/.termux/boot/01-shizuku-edge.sh`) via Termux intents.

### 2. Magisk / Root Control Center & Safety Intelligence
- **Step-by-Step Root Guide (`MagiskRootGuide`)**: Actionable, hardware-aware sequence covering bootloader checks, boot image patching, flashing, verification, and post-root hardening.
- **Module Lifecycle & Inspection (`MagiskModuleManager`, `ModuleZipInspector`, `ModuleConflictDetector`)**:
  - Enumerate enabled, disabled, and pending-removal modules.
  - Install local module `.zip` archives via root CLI with pre-flight ZIP structure inspection (verifying `module.prop`, installer scripts, and risky patterns) and cross-module path/script conflict detection.
- **Bootloop Guard & Rollback (`MagiskSafetyGuard`, `DriftWatchdog`)**:
  - Installs a `service.d` bootloop recovery guard hook.
  - Captures configuration snapshots, computes diffs, and supports rollback workflows.
  - Detects unexpected configuration or module drift after reboots or edits.
- **DenyList Management**: Inspect and update DenyList entries with a zero-permission root app picker (`pm list packages -3`, avoiding `QUERY_ALL_PACKAGES`).
- **Boot Hooks, `resetprop` & `magisk.db` Inspection**: Manage `/data/adb/service.d/01-shizuku-edge.sh` and `/data/adb/post-fs-data.d/01-shizuku-edge-props.sh`, read/inspect system properties, and query `magisk.db` in read-only mode.
- **SELinux AVC Decoder (`SelinuxAvcDecoder`)**: Parses raw `avc: denied` log lines into human-readable summaries and suggests minimal, least-privilege `sepolicy` allow rules.
- **AVB Integrity & Read-Only Partition Tool (`IntegrityAndPartitionTool`)**: Read-only Android Verified Boot (AVB), build tag, debuggable, and security property checks, plus allowlisted read-only `dd` partition backup commands.

### 3. Hardened Embedded MCP Hub (`com.example.mcp`)
Built-in Streamable HTTP **JSON-RPC 2.0** server with **Server-Sent Events** (`GET /mcp/events`), session termination (`DELETE /mcp`), JSON-RPC batch arrays, and SSE progress events (`publishProgress`).

- **Defense-in-Depth Security**:
  - **Keystore-Backed Auth (`SecureTokenStore`)**: Encrypted primary token plus scoped, expiring per-client tokens.
  - **Request Signing & Replay Protection (`McpRequestSigner`)**: Optional HMAC-SHA256 request signing (`X-MCP-Signature`) and timestamp/nonce replay defense (`X-MCP-Timestamp`, `X-MCP-Nonce`).
  - **Network Controls**: Client IP allowlist and sliding-window rate limiting.
  - **On-Device Approval Gate (`DeviceAuthGate`)**: Per-tool policy (`ALLOW_AUTO`, `REQUIRE_APPROVAL`, `DENY`) with optional PIN/biometric confirmation.
  - **Tamper-Evident Audit Trail (`AuditHashChain`)**: SHA-256 hash-chained audit records verifiable directly in-app or over MCP.
- **Discovery & TLS**: Local mDNS service advertisement (`McpMdnsAdvertiser`, `_shizuku-edge-mcp._tcp.`), ready-to-paste client configs (`McpConfigGenerator`), and a Termux Caddy reverse-proxy TLS snippet generator (`McpTlsHelper`).
- **16 MCP Tools**:
  - *Device & Orchestration*: `edge_get_device_profile`, `edge_get_system_status`, `edge_list_tasks`, `edge_list_optimizations`, `edge_get_approval_status`, `edge_set_tuning_mode`, `edge_run_task`, `edge_toggle_optimization`, `edge_dispatch_termux`, `edge_run_shell`
  - *Magisk & Root*: `magisk_get_status`, `magisk_list_modules`, `magisk_list_denylist`, `magisk_get_resetprop`, `magisk_denylist_add`, `magisk_toggle_module`
- **6 Read-Only MCP Resources (`edge://...`)**:
  - `edge://device/profile`
  - `edge://system/status`
  - `edge://magisk/modules`
  - `edge://magisk/integrity`
  - `edge://telemetry/recent`
  - `edge://audit/latest`
- **4 Reusable MCP Prompts**:
  - `diagnose_bootloop_risk`
  - `triage_avc_denials`
  - `tune_dex_governor`
  - `audit_mcp_security`

### 4. Adaptive Device Engine, Workflows & Local AI
- **Hardware & Environment Profiling (`com.example.device`)**: Detects device model, OEM/Samsung DeX mode, CPU topology, RAM headroom, display refresh rate, battery, and thermal status.
- **Tuning Modes & Automation Rules (`AdaptiveConfigEngine`, `ProfileAutomationRules`)**: Auto, Performance, Balanced, and Eco profiles paired with background maintenance scheduling (`EdgeMaintenanceJobService`, `EdgeAutomationReceiver`).
- **Workflows & Pipelines (`OrchestratorRepository`, `WorkflowPipeline`, `WorkflowPreflightAnalyzer`, `TriggerRecipe`)**: Room-backed idempotent task library, chained multi-step pipelines, trigger recipes, and pre-flight safety analysis before execution.
- **Live Telemetry (`TelemetryHistoryStore`, `TelemetrySparkline`)**: In-session RAM, thermal, and battery history rendered with responsive Jetpack Compose Canvas sparklines.
- **Local AI Diagnostics (`com.example.edge`)**: Local model management (`LlamaModelHub`), client bridge (`LocalLlamaClient`), and benchmark-driven parameter tuning (`BenchmarkAutoTuner`) for on-device log triage.

### 5. Encrypted Backups, Diagnostics & Privacy
- **Encrypted Export/Import (`EncryptedBundleCodec`, `BundleExporter`, `BundleRestoreDiff`)**: AES-256-GCM authenticated encryption using PBKDF2-HMAC-SHA256 key derivation, Markdown audit exports, and structured restore diffs before applying backups.
- **Redacted Diagnostics (`RedactedDiagnosticsExporter`, `DiagnosticsRingBuffer`)**: Ring-buffered diagnostic reports with automatic secret/token redaction before sharing.
- **Least-Privilege Permissions**: No `QUERY_ALL_PACKAGES` permission is declared.

### 6. Adaptive Material 3 UI & System Surfaces
- **Design & Navigation**: Dark obsidian Material 3 theme with optional Material You dynamic color, adaptive `NavigationBar` (compact) / `NavigationRail` (medium/expanded), dual-pane Magisk layout on wide screens, and `rememberSaveable` tab state.
- **Command Palette & Scorecard**: Keyboard-accessible `CommandPaletteDialog` (`Ctrl+K` / `Meta+K`) for rapid actions, plus `ReadinessScorecard` for backend and security posture at a glance.
- **System Surfaces**: Home-screen status widget (`EdgeStatusWidgetProvider`) and Quick Settings tiles (`EdgeQuickSettingsTile`, `McpToggleTileService`).

---

## Architecture Overview

| Package | Responsibility |
| --- | --- |
| `com.example.di` | Manual `AppContainer` dependency graph |
| `com.example.data` | Room database (`AppDatabase`, `Daos`, `Entities`), `OrchestratorRepository`, encrypted bundle export/diff |
| `com.example.device` | Hardware detection, adaptive config, automation rules, telemetry history |
| `com.example.shizuku` | Shizuku Binder bridge, ADB mDNS discovery, watchdog, streaming shell, safety guard, script templates |
| `com.example.root` | Multi-root backend, Magisk guide/manager, ZIP inspector, conflict detector, safety guard, drift watchdog, AVC decoder, integrity/partition tool |
| `com.example.mcp` | Embedded JSON-RPC 2.0 + SSE MCP server, foreground service, mDNS, TLS helper, token store, HMAC signer, audit hash chain, resources & prompts |
| `com.example.edge` | Local LLM client, model hub, and benchmark auto-tuner |
| `com.example.termux` | Termux intent execution bridge |
| `com.example.workflow` | Trigger recipes, chained pipelines, preflight analyzer |
| `com.example.system` | Auth gate, diagnostics buffer/redaction, Quick Settings tiles, widget, maintenance job |
| `com.example.ui` | `MainViewModel`, adaptive navigation shell, screens (`Dashboard`, `Tasks`, `Services`, `Magisk`, `DeXOptimizer`, `McpHub`, `AuditLog`, `More`), modular Magisk sections, reusable components & M3 theme |

---

## Build & Verification

Run the local unit and Robolectric test suite:

```bash
./gradlew :app:testDebugUnitTest
```

Included test suites under `app/src/test/java/com/example/`:
- `ExampleRobolectricTest.kt` — app identity and Robolectric smoke checks
- `MagiskIntegrationTest.kt` — Magisk bridge, guide, module manager, and hook behaviors
- `EngineeringWaveTest.kt` — multi-root backend, safety guard, AVC decoder, integrity/partition tool, MCP token scoping, replay protection, and workflow preflight checks
- `TopTierWaveTest.kt` — HMAC request signing, audit hash chain, redacted diagnostics, MCP resources/prompts, ZIP inspection, conflict detection, drift watchdog, and bundle restore diffs
- `WaveTwoEnhancementsTest.kt` — diagnostics ring buffer headers and enhancement coverage
- `EnhancementsUnitTest.kt`, `MainUiCrashTest.kt`, `GreetingScreenshotTest.kt`, `ExampleUnitTest.kt`

---

## Release & Security Checklist

- **Version**: `versionCode = 1`, `versionName = "1.0"` (bump for subsequent releases).
- **Network Security**: `res/xml/network_security_config.xml` blocks cleartext HTTP globally and permits loopback only (`127.0.0.1` / `localhost`) for the local Termux `llama-server` bridge.
- **Backup Hygiene**: `backup_rules.xml` and `data_extraction_rules.xml` exclude `shizuku_edge_mcp_prefs.xml` (Keystore-encrypted tokens) and Room WAL/SHM files from cloud backup and device transfer.
- **R8 & ProGuard**: Release builds enable `isMinifyEnabled = true` and `isShrinkResources = true` with keep rules for `EdgeShellUserService`, `IEdgeShellService`, `rikka.shizuku`, `libsu`, Room, and exported Android components.
- **Release Signing**: Set `KEYSTORE_PATH` (default: `my-upload-key.jks`), `STORE_PASSWORD`, and `KEY_PASSWORD` via environment variables before running `./gradlew :app:bundleRelease` or `./gradlew :app:assembleRelease`.
- **License**: Released under the MIT License (`LICENSE`).

---

## Compatibility & Naming Notes

To preserve seamless upgrades, existing hooks, and Android toolchain invariants after renaming to **Android-Root--Runixlabs** (23 characters, Google Play title-length compatible):
- Kotlin class identifiers omit hyphens (the `Application` class is `AndroidRootRunixlabsApp` and theme is `Theme.AndroidRootRunixlabs`).
- `namespace` (`com.example`) and `applicationId` (`com.aistudio.shizukuedge.kydw`) remain unchanged.
- Existing internal storage preference keys, encrypted bundle format identifier (`shizuku_edge_encrypted_bundle_v1`), environment variable (`SHIZUKU_EDGE_MCP_TOKEN`), mDNS service type (`_shizuku-edge-mcp._tcp.`, honoring RFC 6763 length limits), and deployed boot hook paths (`/data/adb/service.d/01-shizuku-edge.sh`, `/data/adb/post-fs-data.d/01-shizuku-edge-props.sh`, `~/.termux/boot/01-shizuku-edge.sh`) are retained for backward compatibility.
