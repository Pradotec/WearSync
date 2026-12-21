package com.pradotec.wearsync.ancs

/**
 * iOS marks phone calls, FaceTime and apps using the system call screen as calls. Other apps announce
 * theirs with an ordinary notification, recognised here by its text: only for apps that make calls, and
 * only when the whole text is an announcement, so that a message merely mentioning a call never rings.
 */
internal object CallDetector {
    private val APPS = setOf(
        "com.apple.mobilephone", "com.apple.facetime",
        "net.whatsapp.WhatsApp", "net.whatsapp.WhatsAppSMB",
        "com.toyopagroup.picaboo", // Snapchat
        "com.burbn.instagram", "com.facebook.Messenger", "com.facebook.Facebook",
        "ph.telegra.Telegraph", "org.whispersystems.signal", "com.hammerandchisel.discord",
        "com.microsoft.skype.teams", "com.skype.skype", "com.viber", "com.tencent.xin", "jp.naver.line",
        "us.zoom.videomeetings", "com.google.Tachyon",
    )

    private const val KIND = "(?:(?:audio|vocal|voice|vid[ée]o|group|de groupe|whatsapp|facetime) )*"
    private val ANNOUNCEMENTS = listOf(
        "appel ${KIND}entrant(?: (?:de|par) .{1,40})?",
        "incoming ${KIND}call(?: from .{1,40})?",
        "(?:.{1,40} )?(?:vous appelle|t['’]appelle)(?: en vid[ée]o)?",
        "(?:.{1,40} )?is (?:video )?calling(?: you)?",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    fun announcesCall(appId: String, title: String, subtitle: String, message: String): Boolean =
        appId in APPS && listOf(message, subtitle, title).any { text ->
            // Emoji and final punctuation vary between apps and versions.
            val words = text.trim { !it.isLetterOrDigit() }.replace(WHITESPACE, " ")
            ANNOUNCEMENTS.any { it.matches(words) }
        }

    private val WHITESPACE = Regex("[\\s\\u00A0\\u202F]+")
}
