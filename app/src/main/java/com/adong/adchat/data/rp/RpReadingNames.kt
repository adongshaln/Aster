package com.adong.adchat.data.rp

import com.adong.adchat.data.character.mapProseLiterals

/** Immutable, per-search snapshot. Resolves each session's lock and character binding
 * independently. Never consult the active chat while reading another story. */
internal data class RpReadingContext(
    val library: RpPersonaLibrary = RpPersonaLibrary(),
    val fallback: String = ""
) {
    fun names(session: RpSession): RpReadingNames {
        val user = if (library.personas.isEmpty()) fallback else library.resolve(session, fallback).persona.name
        return RpReadingNames(user.ifBlank { RpPersona.DEFAULT_NAME }, session.config.card.macroName.ifBlank { "角色" })
    }
}

/** Presentation only. Never run a card, read variables, substitute a persona description,
 * expand nested values or rewrite the source used for editing, backup and card export. */
internal data class RpReadingNames(val user: String, val character: String) {
    fun display(text: String): String {
        if (!names.containsMatchIn(text)) return text
        // Imported names and repeated tokens must not amplify an index entry without bound.
        var remaining = 128 * 1024
        return mapProseLiterals(text) { prose ->
            names.replace(prose) { hit ->
                val token = hit.groupValues[1].ifEmpty { hit.groupValues[2] }
                val name = if (token.equals("user", true) || token.equals("notChar", true)) user else character
                val extra = (name.length - hit.value.length).coerceAtLeast(0)
                if (extra > remaining) hit.value else {
                    remaining -= extra
                    name
                }
            }
        }
    }

    private companion object {
        val names = Regex(
            """\{\{(user|notChar|char|charIfNotGroup|group|groupNotMuted)\}\}|<(USER|BOT|CHAR|CHARIFNOTGROUP|GROUP)>""",
            RegexOption.IGNORE_CASE
        )
    }
}
