package com.jarvis.assistant.tools

/**
 * Precision safety guard:
 * - Blocks ONLY strict financial/banking & BD MFS apps (bKash, Nagad, Rocket, Upay, CellFin, etc.)
 *   so 98%+ of normal apps, tools, files, browsers, settings, and coding workflows stay completely open.
 * - Guards irreversible destructive actions against misheard voice commands.
 */
object BlockedApps {

    private val STRICT_BANKING_PACKAGES = setOf(
        "com.bKash.customerapp",
        "com.bkash.customerapp",
        "com.konasl.nagad",
        "com.dbbl.mbs.apps.main",
        "com.dbbl.nexus.pay",
        "com.ucb.upay",
        "bd.com.islamicbank.cellfin",
        "com.ibbl.cellfin",
        "com.tap.customer",
        "com.citybank.citytouch",
        "com.bracbank.astha",
        "com.ebl.skybanking",
        "com.google.android.apps.walletnfcrel",
        "com.paypal.android.p2pmobile",
        "com.binance.dev"
    )

    private val STRICT_BANKING_KEYWORDS = listOf(
        "bkash", "বিকাশ",
        "nagad", "নগদ",
        "rocket", "রকেট",
        "upay", "উপায়",
        "cellfin", "সেলফিন",
        "citytouch", "ibanking", "mobile banking"
    )

    private val RISKY_TAP_LABELS = listOf(
        "confirm payment", "place order", "transfer", "send money", "cash out",
        "delete", "remove", "factory reset", "format", "uninstall", "ডিলিট", "মুছুন"
    )

    private val DESTRUCTIVE_SHELL_PATTERNS = listOf(
        Regex("""\brm\s+.*-"""),
        Regex("""\brm\s+"""),
        Regex("""\brmdir\b"""),
        Regex("""\bmkfs\b"""),
        Regex("""\bwipe\b"""),
        Regex("""\bdd\s+"""),
        Regex("""\breboot\s+bootloader\b"""),
        Regex("""\bpm\s+uninstall\b"""),
        Regex("""\bpm\s+clear\b"""),
        Regex("""\bsettings\s+delete\b"""),
        Regex("""\bformat\b"""),
        Regex(""">\s*/dev/""")
    )

    fun isBlockedAppOrPackage(packageName: String?, appName: String?, powerMode: Boolean): Boolean {
        val pkg = packageName?.trim().orEmpty()
        val pkgLower = pkg.lowercase()
        val appLower = appName?.lowercase().orEmpty()
        if (pkg in STRICT_BANKING_PACKAGES || pkgLower in STRICT_BANKING_PACKAGES) return true
        if (STRICT_BANKING_KEYWORDS.any { pkgLower.contains(it) || appLower.contains(it) }) return true
        if (!powerMode && (pkgLower.contains("bank") || pkgLower.contains("wallet"))) return true
        return false
    }

    fun isRiskyTapLabel(label: String): Boolean {
        val normalized = label.lowercase().trim()
        if (normalized.isEmpty() || normalized == "(no label)") return false
        return RISKY_TAP_LABELS.any { risky ->
            normalized.contains(risky)
        }
    }

    fun isDestructiveShellCommand(command: String): Boolean {
        val lower = command.lowercase()
        return DESTRUCTIVE_SHELL_PATTERNS.any { it.containsMatchIn(lower) }
    }

    fun isSensitivePathWrite(path: String): Boolean {
        val clean = path.trim().lowercase()
        return clean.startsWith("/system") ||
            clean.startsWith("/vendor") ||
            clean.startsWith("/boot") ||
            clean.startsWith("/dev") ||
            clean.startsWith("/data/system")
    }
}
