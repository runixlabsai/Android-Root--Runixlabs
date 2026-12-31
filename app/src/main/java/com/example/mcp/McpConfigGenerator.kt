package com.example.mcp

import java.net.URI

/**
 * Generates ready-to-use MCP Hub configuration snippets (Streamable HTTP JSON,
 * Termux Python stdio bridge, and curl health/test commands) without embedding
 * raw secrets inside exported templates.
 */
object McpConfigGenerator {

    fun buildHubConfigJson(config: McpServerConfig, includeTokenInline: Boolean = false): String {
        val tokenValue = if (includeTokenInline) config.bearerToken else "\${SHIZUKU_EDGE_MCP_TOKEN}"
        val host = if (config.allowLan) "<DEVICE_LAN_IP>" else "127.0.0.1"
        return """{
  "mcpServers": {
    "android-root--runixlabs": {
      "transport": "streamable-http",
      "url": "http://$host:${config.port}/mcp",
      "headers": {
        "Authorization": "Bearer $tokenValue"
      }
    }
  }
}"""
    }

    fun buildStdioBridgeScript(config: McpServerConfig): String {
        val host = if (config.allowLan) "<DEVICE_LAN_IP>" else "127.0.0.1"
        return """#!/usr/bin/env python3
\"\"\"Android-Root--Runixlabs MCP stdio <-> Streamable HTTP bridge for MCP hubs.
Set SHIZUKU_EDGE_MCP_TOKEN in your hub or shell environment before launching.
\"\"\"
import json
import os
import sys
import urllib.error
import urllib.request

ENDPOINT = os.environ.get("SHIZUKU_EDGE_MCP_URL", "http://$host:${config.port}/mcp")
TOKEN = os.environ.get("SHIZUKU_EDGE_MCP_TOKEN", "")

if not TOKEN:
    sys.stderr.write("ERROR: SHIZUKU_EDGE_MCP_TOKEN environment variable is required.\n")
    sys.exit(2)

def forward(raw_line: str):
    req = urllib.request.Request(
        ENDPOINT,
        data=raw_line.encode("utf-8"),
        headers={
            "Content-Type": "application/json",
            "Authorization": f"Bearer {TOKEN}",
        },
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=20) as resp:
            body = resp.read().decode("utf-8").strip()
            if body:
                sys.stdout.write(body + "\n")
                sys.stdout.flush()
    except urllib.error.HTTPError as e:
        detail = e.read().decode("utf-8", errors="replace").strip()
        err = {"jsonrpc": "2.0", "id": None, "error": {"code": -32000, "message": f"HTTP {e.code}: {detail}"}}
        sys.stdout.write(json.dumps(err) + "\n")
        sys.stdout.flush()
    except Exception as e:
        err = {"jsonrpc": "2.0", "id": None, "error": {"code": -32000, "message": str(e)}}
        sys.stdout.write(json.dumps(err) + "\n")
        sys.stdout.flush()

for line in sys.stdin:
    line = line.strip()
    if line:
        forward(line)
"""
    }

    fun buildCurlTestCommand(config: McpServerConfig): String {
        val host = if (config.allowLan) "<DEVICE_LAN_IP>" else "127.0.0.1"
        return """export SHIZUKU_EDGE_MCP_TOKEN="<paste-token-from-app>"
curl -sS -X POST "http://$host:${config.port}/mcp" \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer ${'$'}SHIZUKU_EDGE_MCP_TOKEN" \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}'"""
    }

    fun isValidHubUrl(raw: String): Boolean {
        return try {
            val uri = URI(raw.trim())
            val scheme = uri.scheme?.lowercase()
            (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }
}
