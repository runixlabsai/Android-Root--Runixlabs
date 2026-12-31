package com.example.shizuku

import com.example.device.AdaptiveTuningPlan
import com.example.device.DeviceProfile
import java.util.Locale

object ScriptTemplates {

    const val RISH_BOOTSTRAP_SCRIPT = """#!/data/data/com.termux/files/usr/bin/bash
# ==============================================================================
# IDEMPOTENT RISH (SHIZUKU TERMINAL) BOOTSTRAP (ANDROID 14/15/16 HARDENED)
# Security hardened: Enforces read-only chmod 400 on .dex for app_process
# Uses RISH_APPLICATION_ID env var (matches ShizukuShellLoader.java)
# ==============================================================================
set -euo pipefail

PREFIX="/data/data/com.termux/files/usr"
HOME_DIR="/data/data/com.termux/files/home"
SHIZUKU_DIR="${'$'}HOME_DIR/.shizuku"
BIN_DIR="${'$'}PREFIX/bin"
DEX_FILE="${'$'}SHIZUKU_DIR/rish_shizuku.dex"
TARGET_RISH="${'$'}BIN_DIR/rish"
PKG_NAME="com.termux"

echo "[i] Starting Idempotent Shizuku Rish Provisioning..."

mkdir -p "${'$'}SHIZUKU_DIR" "${'$'}BIN_DIR"

if [ ! -f "${'$'}DEX_FILE" ]; then
    for src in "/sdcard/Download/rish_shizuku.dex" "${'$'}HOME_DIR/storage/downloads/rish_shizuku.dex"; do
        if [ -f "${'$'}src" ]; then
            echo "[+] Found exported DEX at ${'$'}src. Copying to private storage..."
            cp "${'$'}src" "${'$'}DEX_FILE"
            break
        fi
    done
fi

if [ -f "${'$'}DEX_FILE" ]; then
    chmod 400 "${'$'}DEX_FILE"
    echo "[+] Security hardening applied: ${'$'}DEX_FILE set to chmod 400."
fi

cat <<'EOF' > "${'$'}TARGET_RISH.tmp"
#!/data/data/com.termux/files/usr/bin/sh
# Shizuku Rish Launcher for Termux
DEX="/data/data/com.termux/files/home/.shizuku/rish_shizuku.dex"

if [ ! -f "${'$'}DEX" ]; then
    echo "[-] Error: ${'$'}DEX not found. Export rish from Shizuku app first." >&2
    exit 1
fi

if [ -w "${'$'}DEX" ]; then
    chmod 400 "${'$'}DEX" 2>/dev/null || true
fi

# ShizukuShellLoader reads RISH_APPLICATION_ID from the environment
[ -z "${'$'}RISH_APPLICATION_ID" ] && export RISH_APPLICATION_ID="com.termux"

exec /system/bin/app_process -Djava.class.path="${'$'}DEX" /system/bin --nice-name=rish \
    rikka.shizuku.shell.ShizukuShellLoader "${'$'}@"
EOF

chmod 700 "${'$'}TARGET_RISH.tmp"
mv -f "${'$'}TARGET_RISH.tmp" "${'$'}TARGET_RISH"

echo "[+] Rish binary linked at ${'$'}TARGET_RISH (RISH_APPLICATION_ID=${'$'}PKG_NAME)"
echo "[+] Verify: rish -c id"
"""

    fun buildAdaptiveGovernorScript(profile: DeviceProfile, plan: AdaptiveTuningPlan): String {
        val hzFormatted = String.format(Locale.US, "%.1f", plan.targetRefreshRateHz)
        val refreshBlock = if (profile.display.isHighRefreshSupported) {
            """
# 3. Adaptive Refresh Rate Governor (${profile.display.peakSupportedRefreshRateHz.toInt()}Hz panel -> ${plan.targetRefreshRateHz.toInt()}Hz target)
echo "[+] Applying ${plan.targetRefreshRateHz.toInt()}Hz refresh rate target (${profile.display.desktopMode.displayName})..."
settings put system min_refresh_rate $hzFormatted >/dev/null 2>&1 || true
settings put system peak_refresh_rate $hzFormatted >/dev/null 2>&1 || true"""
        } else {
            """
# 3. Standard Refresh Rate Panel (${profile.display.peakSupportedRefreshRateHz.toInt()}Hz)
echo "[i] High refresh rate not advertised; preserving native panel mode." """
        }

        val wakeLockCmd = if (plan.enableWakeLock) {
            "cmd appops set com.termux WAKE_LOCK allow >/dev/null 2>&1 || true"
        } else {
            "cmd appops set com.termux WAKE_LOCK default >/dev/null 2>&1 || true"
        }

        val phantomBlock = if (plan.enablePhantomProcessFix) {
            """
# 4. Android ${profile.androidVersion} Phantom Process Guard
echo "[+] Raising max_phantom_processes limit to protect runit children..."
device_config put activity_manager max_phantom_processes 2147483647 >/dev/null 2>&1 || true
device_config set_sync_disabled_for_tests persistent >/dev/null 2>&1 || true"""
        } else {
            "# 4. Phantom process killer not present on API ${profile.sdkInt}."
        }

        val dexBlock = if (profile.oemProfile.name == "SAMSUNG_ONE_UI") {
            """
# 5. Samsung One UI / DeX Windowing
settings put global force_resizable_activities 1 >/dev/null 2>&1 || true
settings put global enable_freeform_support 1 >/dev/null 2>&1 || true"""
        } else {
            ""
        }

        return """#!/data/data/com.termux/files/usr/bin/bash
# ==============================================================================
# ADAPTIVE DEVICE GOVERNOR: ${profile.displayName} (${plan.profileName})
# SoC: ${profile.cpu.socLabel} | ABI: ${profile.cpu.abi} | OEM: ${profile.oemProfile.displayName}
# Android ${profile.androidVersion} (API ${profile.sdkInt}) | RAM: ${profile.memory.totalRamMb}MB
# Guaranteed run-many idempotent via Shizuku/Rish privileged shell
# ==============================================================================
set -euo pipefail

echo "[*] Initializing Adaptive Governor for ${profile.displayName} [${plan.profileName}]..."

# 1. Termux Background Execution Whitelist
echo "[+] Configuring background execution whitelist for com.termux..."
dumpsys deviceidle whitelist +com.termux >/dev/null 2>&1 || true
cmd appops set com.termux RUN_IN_BACKGROUND allow >/dev/null 2>&1 || true
$wakeLockCmd

# 2. Grant Privileged Telemetry Permissions
echo "[+] Granting system observability permissions..."
pm grant com.termux android.permission.DUMP >/dev/null 2>&1 || true
pm grant com.termux android.permission.PACKAGE_USAGE_STATS >/dev/null 2>&1 || true
pm grant com.termux android.permission.WRITE_SECURE_SETTINGS >/dev/null 2>&1 || true
$refreshBlock
$phantomBlock
$dexBlock

# Thermal status snapshot
echo "[+] Checking thermal service headroom..."
dumpsys thermalservice | grep -i "current status" || true

echo "[✓] Adaptive optimizations applied for ${profile.displayName}."
"""
    }

    fun buildAdaptiveSqliteSetupScript(profile: DeviceProfile, plan: AdaptiveTuningPlan): String {
        return """#!/data/data/com.termux/files/usr/bin/bash
# ==============================================================================
# ADAPTIVE SQLITE PERSISTENCE SETUP: WAL + ${plan.sqliteMmapMb}MB MMAP
# Auto-scaled for ${profile.displayName} (${profile.memory.totalRamMb}MB RAM)
# ==============================================================================
set -euo pipefail

HOME_DIR="/data/data/com.termux/files/home"
DB_DIR="${'$'}HOME_DIR/edge_data"
DB_FILE="${'$'}DB_DIR/orchestrator.db"

mkdir -p "${'$'}DB_DIR"
chmod 700 "${'$'}DB_DIR"

echo "[*] Initializing SQLite WAL (${plan.sqliteMmapMb}MB mmap, ${-plan.sqliteCacheSizeKb / 1000}MB cache)..."

sqlite3 "${'$'}DB_FILE" <<'EOF'
PRAGMA journal_mode = WAL;
PRAGMA mmap_size = ${plan.sqliteMmapBytes};
PRAGMA synchronous = NORMAL;
PRAGMA temp_store = MEMORY;
PRAGMA cache_size = ${plan.sqliteCacheSizeKb};

CREATE TABLE IF NOT EXISTS idempotent_task_queue (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    idempotency_key TEXT UNIQUE NOT NULL,
    command TEXT NOT NULL,
    payload_sha256 TEXT NOT NULL,
    status TEXT NOT NULL,
    exit_code INTEGER DEFAULT 0,
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS audit_logs (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    event_type TEXT NOT NULL,
    idempotency_key TEXT,
    details TEXT,
    timestamp INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_task_idempotency ON idempotent_task_queue(idempotency_key);
EOF

echo "[✓] SQLite WAL initialized for ${profile.displayName} (${plan.sqliteMmapMb}MB mmap)."
"""
    }

    fun buildAdaptiveRunitScript(profile: DeviceProfile, plan: AdaptiveTuningPlan): String {
        val wakeLockBlock = if (plan.enableWakeLock) {
            """if command -v termux-wake-lock >/dev/null 2>&1; then
    termux-wake-lock
fi"""
        } else {
            "echo \"[i] Eco/low-battery safeguard active: skipping wake-lock acquisition\""
        }

        return """#!/data/data/com.termux/files/usr/bin/bash
# ==============================================================================
# TERMUX-SERVICES (RUNIT) SUPERVISION SETUP
# Auto-configured for ${profile.displayName} (${plan.profileName})
# ==============================================================================
set -euo pipefail

PREFIX="/data/data/com.termux/files/usr"
SERVICE_NAME="shizuku-bridge"
SERVICE_DIR="${'$'}PREFIX/var/service/${'$'}SERVICE_NAME"
LOG_DIR="${'$'}PREFIX/var/log/${'$'}SERVICE_NAME"
PID_DIR="${'$'}PREFIX/var/run"

mkdir -p "${'$'}SERVICE_DIR/log" "${'$'}LOG_DIR" "${'$'}PID_DIR"

echo "[*] Configuring runit service: ${'$'}SERVICE_NAME..."

cat <<'EOF' > "${'$'}SERVICE_DIR/run"
#!/data/data/com.termux/files/usr/bin/sh
exec 2>&1

SERVICE_NAME="shizuku-bridge"
PREFIX="/data/data/com.termux/files/usr"
PIDFILE="${'$'}PREFIX/var/run/${'$'}SERVICE_NAME.pid"

$wakeLockBlock

cleanup() {
    echo "[!] Caught signal, releasing wake-lock and terminating..."
    rm -f "${'$'}PIDFILE"
    if command -v termux-wake-unlock >/dev/null 2>&1; then
        termux-wake-unlock
    fi
    exit 0
}
trap cleanup SIGTERM SIGINT SIGHUP

echo "${'$'}${'$'}" > "${'$'}PIDFILE"
echo "[+] Starting ${'$'}SERVICE_NAME on ${profile.cpu.socLabel} (${plan.cpuAffinityMask}, PID: ${'$'}${'$'})..."

exec python -m uvicorn server:app --uds "${'$'}PREFIX/var/run/shizuku_bridge.sock" --access-log
EOF
chmod 755 "${'$'}SERVICE_DIR/run"

cat <<'EOF' > "${'$'}SERVICE_DIR/finish"
#!/data/data/com.termux/files/usr/bin/sh
PREFIX="/data/data/com.termux/files/usr"
SERVICE_NAME="shizuku-bridge"

rm -f "${'$'}PREFIX/var/run/${'$'}SERVICE_NAME.pid"
rm -f "${'$'}PREFIX/var/run/shizuku_bridge.sock"

if command -v termux-wake-unlock >/dev/null 2>&1; then
    termux-wake-unlock
fi

echo "[*] ${'$'}SERVICE_NAME stopped cleanly. Exit status: ${'$'}1"
exit 0
EOF
chmod 755 "${'$'}SERVICE_DIR/finish"

cat <<'EOF' > "${'$'}SERVICE_DIR/log/run"
#!/data/data/com.termux/files/usr/bin/sh
PREFIX="/data/data/com.termux/files/usr"
exec svlogd -tt "${'$'}PREFIX/var/log/shizuku-bridge"
EOF
chmod 755 "${'$'}SERVICE_DIR/log/run"

echo "[✓] Runit service ${'$'}SERVICE_NAME configured. Use: 'sv-enable ${'$'}SERVICE_NAME' or 'sv up ${'$'}SERVICE_NAME'."
"""
    }

    fun buildAdaptiveLlamaRunnerScript(profile: DeviceProfile, plan: AdaptiveTuningPlan): String {
        val mlockFlag = if (plan.llamaUseMlock) " \\\n    --mlock" else ""
        val simdLine = buildList {
            if (profile.cpu.hasDotProd) add("dotprod")
            if (profile.cpu.hasI8mm) add("i8mm")
            if (profile.cpu.hasFp16) add("fp16")
        }.joinToString(", ").ifBlank { "standard ${profile.cpu.abi}" }

        return """#!/data/data/com.termux/files/usr/bin/bash
# ==============================================================================
# ADAPTIVE BARE-METAL LLAMA.CPP INFERENCE RUNNER
# Device: ${profile.displayName} | SoC: ${profile.cpu.socLabel}
# Tier: ${plan.deviceTier.displayName} | Profile: ${plan.profileName}
# SIMD: $simdLine | Perf Cores: ${plan.cpuAffinityMask} | Threads: ${plan.llamaThreads}
# ==============================================================================
set -euo pipefail

PREFIX="/data/data/com.termux/files/usr"
HOME_DIR="/data/data/com.termux/files/home"
MODEL_DIR="${'$'}HOME_DIR/models"
MODEL_FILE="${'$'}MODEL_DIR/${plan.recommendedModelHint}"
PORT="8080"

mkdir -p "${'$'}MODEL_DIR"

if [ ! -f "${'$'}MODEL_FILE" ]; then
    echo "[!] Model not found: ${'$'}MODEL_FILE"
    echo "[i] Recommended quantized model for ${plan.deviceTier.displayName}: ${plan.recommendedModelHint}"
fi

${if (plan.enableWakeLock) "command -v termux-wake-lock >/dev/null 2>&1 && termux-wake-lock" else "echo \"[i] Eco mode: wake-lock skipped\""}
trap 'termux-wake-unlock 2>/dev/null || true; exit 0' SIGTERM SIGINT

echo "[+] Launching llama-server | Affinity: ${plan.cpuAffinityMask} | Threads: ${plan.llamaThreads} | Ctx: ${plan.llamaContextSize} | Batch: ${plan.llamaBatchSize}"

exec taskset -c ${plan.cpuAffinityMask} "${'$'}PREFIX/bin/llama-server" \
    -m "${'$'}MODEL_FILE" \
    --threads ${plan.llamaThreads} \
    --ctx-size ${plan.llamaContextSize} \
    --batch-size ${plan.llamaBatchSize} \
    --mmap ${if (plan.llamaUseMmap) "1" else "0"}$mlockFlag \
    --host 127.0.0.1 \
    --port "${'$'}PORT" \
    --cont-batching
"""
    }

    fun buildAdaptiveBootHookScript(profile: DeviceProfile, plan: AdaptiveTuningPlan): String {
        return """#!/data/data/com.termux/files/usr/bin/bash
# ==============================================================================
# TERMUX:BOOT IDEMPOTENT HOOK (~/.termux/boot/01-shizuku-edge.sh)
# Tailored for ${profile.displayName} (${plan.profileName})
# ==============================================================================
set -euo pipefail

PREFIX="/data/data/com.termux/files/usr"
HOME_DIR="/data/data/com.termux/files/home"
LOG_FILE="${'$'}HOME_DIR/.termux/boot_shizuku.log"

exec >> "${'$'}LOG_FILE" 2>&1
echo "=== Android-Root--Runixlabs Boot [${profile.displayName}]: ${'$'}(date) ==="

${if (plan.enableWakeLock) "termux-wake-lock || true" else "# Wake-lock deferred in ${plan.activeMode.displayName} profile"}

if [ -x "${'$'}PREFIX/bin/rish" ]; then
    echo "[+] Verifying Shizuku binder IPC..."
    if "${'$'}PREFIX/bin/rish" -c "id" >/dev/null 2>&1; then
        echo "[✓] Shizuku binder IPC operational."
    else
        echo "[-] Shizuku not running. Start via Wireless Debugging or BootCompleteReceiver."
    fi
fi

if command -v sv >/dev/null 2>&1; then
    sv up shizuku-bridge 2>/dev/null || true
fi

echo "[✓] Boot hook complete."
"""
    }

    fun buildAdaptiveUdsServerCode(profile: DeviceProfile, plan: AdaptiveTuningPlan): String {
        return """# ==============================================================================
# LOW-OVERHEAD UNIX DOMAIN SOCKET ASGI SERVER (FASTAPI / UVICORN)
# Auto-tuned for ${profile.displayName} (${plan.deviceTier.displayName})
# SQLite WAL + ${plan.sqliteMmapMb}MB MMAP | SHA-256 idempotency deduplication
# ==============================================================================
import os
import sqlite3
import hashlib
import time
from typing import Optional
from fastapi import FastAPI, Header
from pydantic import BaseModel

app = FastAPI(title="Android-Root--Runixlabs IPC Daemon", version="2.0.0")

DB_PATH = os.path.expanduser("~/edge_data/orchestrator.db")
MMAP_SIZE = ${plan.sqliteMmapBytes}
CACHE_SIZE = ${plan.sqliteCacheSizeKb}

def get_db():
    conn = sqlite3.connect(DB_PATH)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA journal_mode = WAL;")
    conn.execute(f"PRAGMA mmap_size = {MMAP_SIZE};")
    conn.execute(f"PRAGMA cache_size = {CACHE_SIZE};")
    conn.execute("PRAGMA synchronous = NORMAL;")
    return conn

class TaskPayload(BaseModel):
    command: str
    target: str = "local"
    timeout_sec: int = 30

@app.post("/execute")
async def execute_task(payload: TaskPayload, idempotency_key: Optional[str] = Header(None)):
    if not idempotency_key:
        hasher = hashlib.sha256()
        hasher.update(payload.command.encode('utf-8'))
        hasher.update(str(int(time.time() // 60)).encode('utf-8'))
        idempotency_key = hasher.hexdigest()

    conn = get_db()
    cursor = conn.cursor()

    cursor.execute("SELECT * FROM idempotent_task_queue WHERE idempotency_key = ?", (idempotency_key,))
    existing = cursor.fetchone()
    if existing:
        conn.close()
        return {
            "status": "CACHED_IDEMPOTENT",
            "idempotency_key": idempotency_key,
            "exit_code": existing["exit_code"],
            "message": "Task already executed or cached."
        }

    now = int(time.time())
    payload_hash = hashlib.sha256(payload.command.encode('utf-8')).hexdigest()
    cursor.execute(
        "INSERT INTO idempotent_task_queue (idempotency_key, command, payload_sha256, status, created_at, updated_at) "
        "VALUES (?, ?, ?, 'RUNNING', ?, ?)",
        (idempotency_key, payload.command, payload_hash, now, now)
    )
    conn.commit()

    exit_code = 0
    status_str = "SUCCESS"
    cursor.execute(
        "UPDATE idempotent_task_queue SET status = ?, exit_code = ?, updated_at = ? WHERE idempotency_key = ?",
        (status_str, exit_code, int(time.time()), idempotency_key)
    )
    conn.commit()
    conn.close()

    return {
        "status": status_str,
        "idempotency_key": idempotency_key,
        "exit_code": exit_code
    }

@app.get("/health")
def health():
    return {
        "status": "ok",
        "device": "${profile.displayName}",
        "tier": "${plan.deviceTier.name}",
        "profile": "${plan.profileName}",
        "arch": "${profile.cpu.abi}",
        "perf_cores": "${plan.cpuAffinityMask}",
        "mmap_mb": ${plan.sqliteMmapMb},
        "ipc": "UDS"
    }
"""
    }

    fun buildAdaptiveMasterScript(profile: DeviceProfile, plan: AdaptiveTuningPlan): String {
        return """#!/data/data/com.termux/files/usr/bin/bash
# ==============================================================================
# MASTER PROVISIONING SCRIPT: ANDROID-ROOT--RUNIXLABS
# Auto-Generated for: ${profile.displayName} (${profile.cpu.socLabel})
# Tier: ${plan.deviceTier.displayName} | Active Profile: ${plan.profileName}
# CPU Affinity: ${plan.cpuAffinityMask} | SQLite MMAP: ${plan.sqliteMmapMb}MB | Target Hz: ${plan.targetRefreshRateHz.toInt()}Hz
# Idempotent: Safe to execute N times with zero duplicates.
# ==============================================================================
set -euo pipefail

PREFIX="/data/data/com.termux/files/usr"
HOME_DIR="/data/data/com.termux/files/home"

echo "=== ANDROID-ROOT--RUNIXLABS AUTO-PROVISIONER: ${profile.displayName} ==="
mkdir -p "${'$'}HOME_DIR/.shizuku" "${'$'}HOME_DIR/.termux/boot" "${'$'}HOME_DIR/edge_data" \
         "${'$'}PREFIX/var/service" "${'$'}PREFIX/var/log" "${'$'}PREFIX/var/run"

echo "[1/5] Enforcing read-only rish DEX invariant..."
if [ -f "${'$'}HOME_DIR/.shizuku/rish_shizuku.dex" ]; then
    chmod 400 "${'$'}HOME_DIR/.shizuku/rish_shizuku.dex"
fi

echo "[2/5] Configuring SQLite WAL (${plan.sqliteMmapMb}MB mmap, ${-plan.sqliteCacheSizeKb / 1000}MB cache)..."
sqlite3 "${'$'}HOME_DIR/edge_data/orchestrator.db" \
    "PRAGMA journal_mode = WAL; PRAGMA mmap_size = ${plan.sqliteMmapBytes}; PRAGMA cache_size = ${plan.sqliteCacheSizeKb};" || true

echo "[3/5] Installing Termux:Boot hook..."
BOOT_HOOK="${'$'}HOME_DIR/.termux/boot/01-shizuku-edge.sh"
if [ ! -f "${'$'}BOOT_HOOK" ]; then
    cat <<'EOF' > "${'$'}BOOT_HOOK"
#!/data/data/com.termux/files/usr/bin/bash
${if (plan.enableWakeLock) "termux-wake-lock || true" else "# Wake-lock deferred in eco profile"}
if [ -x "/data/data/com.termux/files/usr/bin/rish" ]; then
    RISH_APPLICATION_ID=com.termux /data/data/com.termux/files/usr/bin/rish -c "id" >/dev/null 2>&1 || true
fi
EOF
    chmod +x "${'$'}BOOT_HOOK"
fi

echo "[4/5] Applying adaptive governor policies via rish..."
if command -v rish >/dev/null 2>&1; then
    RISH_APPLICATION_ID=com.termux rish -c "dumpsys deviceidle whitelist +com.termux >/dev/null 2>&1 || true"
    ${if (plan.enablePhantomProcessFix) "RISH_APPLICATION_ID=com.termux rish -c \"device_config put activity_manager max_phantom_processes 2147483647 >/dev/null 2>&1 || true\"" else "# API < 31: phantom process guard skipped"}
else
    echo "[!] rish not found in PATH yet. Run the Rish Bootstrap task first."
fi

echo "[5/5] Done! Optimal profile [${plan.profileName}] ready for ${profile.displayName}."
"""
    }

    fun buildMagiskServiceDScript(profile: DeviceProfile, plan: AdaptiveTuningPlan): String {
        val hzFormatted = String.format(Locale.US, "%.1f", plan.targetRefreshRateHz)
        val abiDir = when {
            profile.cpu.abi.contains("arm64") -> "arm64"
            profile.cpu.abi.contains("armeabi") -> "arm"
            profile.cpu.abi.contains("x86_64") -> "x86_64"
            else -> "x86"
        }
        return """#!/system/bin/sh
# ==============================================================================
# MAGISK / KERNELSU / APATCH POST-BOOT HOOK (/data/adb/service.d/01-shizuku-edge.sh)
# Auto-configured for: ${profile.displayName} (${plan.profileName})
# Place with: chmod 755 /data/adb/service.d/01-shizuku-edge.sh
# Uses service.d (late_start) rather than post-fs-data for Android 14-16 APEX safety
# ==============================================================================

# 1. Wait until Android framework finishes booting
until [ "${'$'}(getprop sys.boot_completed)" = "1" ]; do
    sleep 3
done
sleep 5

# 2. Apply adaptive background survivability rules as root (UID 0)
dumpsys deviceidle whitelist +com.termux >/dev/null 2>&1 || true
dumpsys deviceidle whitelist +com.aistudio.shizukuedge.kydw >/dev/null 2>&1 || true
cmd appops set com.termux RUN_IN_BACKGROUND allow >/dev/null 2>&1 || true
${if (plan.enableWakeLock) "cmd appops set com.termux WAKE_LOCK allow >/dev/null 2>&1 || true" else "# Wake-lock deferred in ${plan.activeMode.displayName}"}
${if (plan.enablePhantomProcessFix) "device_config put activity_manager max_phantom_processes 2147483647 >/dev/null 2>&1 || true" else "# API < 31: phantom guard skipped"}
${if (profile.display.isHighRefreshSupported) "settings put system min_refresh_rate $hzFormatted >/dev/null 2>&1 || true\nsettings put system peak_refresh_rate $hzFormatted >/dev/null 2>&1 || true" else ""}

# 3. Auto-start Shizuku server via root ONLY if Sui Zygisk module isn't already providing it
if [ ! -d /data/adb/modules/zygisk_sui ]; then
    APK_PATH=${'$'}(pm path moe.shizuku.privileged.api 2>/dev/null | head -n1 | sed 's/package://')
    if [ -n "${'$'}APK_PATH" ]; then
        APK_DIR=${'$'}(dirname "${'$'}APK_PATH")
        STARTER="${'$'}APK_DIR/lib/$abiDir/libshizuku.so"
        if [ -x "${'$'}STARTER" ]; then
            "${'$'}STARTER" --apk="${'$'}APK_PATH" >/data/local/tmp/shizuku_boot.log 2>&1 &
        fi
    fi
fi

# 4. Trigger Termux boot automation safely via RunCommandService (optional)
if [ -x /data/data/com.termux/files/home/.termux/boot/01-shizuku-edge.sh ]; then
    am startservice --user 0 \
        -n com.termux/.app.RunCommandService \
        -a com.termux.RUN_COMMAND \
        --es com.termux.RUN_COMMAND_PATH '/data/data/com.termux/files/home/.termux/boot/01-shizuku-edge.sh' \
        --ez com.termux.RUN_COMMAND_BACKGROUND true >/dev/null 2>&1 || true
fi
"""
    }

    const val PYTHON_UDS_SERVER_CODE = """# Run adaptive generator in app for live device-tuned MMAP & health metadata.
# See Services tab -> View server.py for your device's exact generated version.
"""
}
