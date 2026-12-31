package com.example.shizuku;

// Official Shizuku UserService AIDL interface (replaces deprecated Shizuku#newProcess).
// Transaction code 16777114 is mandatory for Shizuku's destroy() lifecycle hook.
interface IEdgeShellService {
    void destroy() = 16777114;

    int getUid() = 1;

    // Returns [exitCode, stdout, stderr]
    String[] exec(String command, long timeoutMs) = 2;
}
