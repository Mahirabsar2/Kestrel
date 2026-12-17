package com.kestrel.app.security

import com.kestrel.app.model.PermissionMode
import com.kestrel.app.model.RiskLevel

class PermissionManager(
    var mode: PermissionMode = PermissionMode.ASK,
    initialAlwaysAllowed: Set<String> = emptySet()
) {
    private val alwaysAllowed = initialAlwaysAllowed.toMutableSet()

    fun decide(tool: String, risk: RiskLevel): Boolean = when {
        // Explicit policy: EXTERNAL and DANGEROUS actions always require a fresh approval.
        risk == RiskLevel.EXTERNAL || risk == RiskLevel.DANGEROUS -> false
        tool in alwaysAllowed -> true
        mode == PermissionMode.PLAN && risk == RiskLevel.READ -> true
        mode == PermissionMode.AUTO_READ && risk == RiskLevel.READ -> true
        mode == PermissionMode.AUTO_READ_WRITE && risk in setOf(RiskLevel.READ, RiskLevel.WRITE) -> true
        else -> false
    }

    fun alwaysAllow(tool: String) { alwaysAllowed += tool }
    fun revoke(tool: String) { alwaysAllowed -= tool }
    fun allowedTools(): Set<String> = alwaysAllowed.toSet()
}
