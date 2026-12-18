package com.fahriadison.astral.core.source

import java.util.Locale

/**
 * Clean-room multi-artist splitter that separates collaborative artist tags
 * (e.g. "Daft Punk feat. Julian Casablancas", "Artist A; Artist B", "A, B & C")
 * while preserving well-known compound artist names (e.g. "AC/DC", "Simon & Garfunkel",
 * "Earth, Wind & Fire", "Tyler, The Creator").
 */
object ArtistSplitter {

    private val PROTECTED_COMPOUND_ARTISTS: Set<String> = setOf(
        "ac/dc",
        "simon & garfunkel",
        "earth, wind & fire",
        "tyler, the creator",
        "guns n' roses",
        "hall & oates",
        "daryl hall & john oates",
        "florence + the machine",
        "florence and the machine",
        "above & beyond",
        "mumford & sons",
        "crosby, stills & nash",
        "crosby, stills, nash & young",
        "kool & the gang",
        "sly & the family stone",
        "brooks & dunn",
        "tegan and sara",
        "chase & status",
        "echo & the bunnymen",
        "huey lewis & the news",
        "tom petty & the heartbreakers",
        "bob marley & the wailers",
        "nick cave & the bad seeds",
        "bruce springsteen & the e street band",
        "siouxsie and the banshees",
        "peter, paul and mary",
        "emerson, lake & palmer",
        "blood, sweat & tears",
        "martha & the vandellas",
        "gladys knight & the pips",
        "ike & tina turner",
        "sonny & cher",
        "ashford & simpson",
        "sam & dave",
        "bell biv devoe",
        "me & u",
        "savage garden",
        "of monsters and men",
        "belle & sebastian",
        "belle and sebastian",
        "coheed and cambria",
        "she & him",
        "angus & julia stone",
        "oh wonder",
        "rodrigo y gabriela",
        "wisconsin death trip",
        "salt-n-pepa",
        "run-d.m.c.",
        "panic! at the disco",
        "twenty one pilots",
        "noah",
        "sheila on 7",
        "dewa 19",
        "maliq & d'essentials",
        "hivi!",
        "ran",
        "gac",
        "efek rumah kaca",
        "payung teduh",
        "fourtwnty",
        "barasuara",
        "reality club",
        "the overtunes",
        "endah n rhesa",
        "stars and rabbit",
        "white shoes & the couples company",
    )

    // Delimiters: semicolon, explicit feat./ft./featuring/with/vs., slash with spaces,
    // comma, ampersand with spaces, or " x " collaboration marker.
    private val FEATURE_REGEX = Regex(
        pattern = """(?i)\s+(?:feat\.?|ft\.?|featuring|with|vs\.?)\s+""",
    )
    private val PRIMARY_SPLIT_REGEX = Regex(
        pattern = """\s*;\s*|\s+/\s+|\s*,\s*|\s+&\s+|\s+[xX×]\s+""",
    )
    private val TRAILING_PARENS_FEAT_REGEX = Regex(
        pattern = """(?i)\((?:feat\.?|ft\.?|featuring)\s+([^)]+)\)""",
    )

    fun split(rawArtist: String, enabled: Boolean = true): List<String> {
        val trimmed = rawArtist.trim()
        if (trimmed.isEmpty()) return listOf("Unknown Artist")
        if (!enabled) return listOf(trimmed)

        val lower = trimmed.lowercase(Locale.US)
        if (lower in PROTECTED_COMPOUND_ARTISTS) {
            return listOf(trimmed)
        }

        // Extract any "(feat. X)" parenthetical collaborators first.
        val collected = ArrayList<String>(4)
        var working = trimmed
        TRAILING_PARENS_FEAT_REGEX.findAll(trimmed).forEach { match ->
            val inside = match.groupValues.getOrNull(1)?.trim().orEmpty()
            if (inside.isNotEmpty()) {
                collected.addAll(splitSegment(inside))
            }
        }
        working = TRAILING_PARENS_FEAT_REGEX.replace(working, "").trim()

        val primaryParts = splitSegment(working)
        val merged = ArrayList<String>(primaryParts.size + collected.size)
        merged.addAll(primaryParts)
        merged.addAll(collected)

        val seenLower = HashSet<String>(merged.size)
        val result = ArrayList<String>(merged.size)
        for (item in merged) {
            val clean = item.trim().trimEnd(',', ';', '&', '/').trim()
            if (clean.isEmpty()) continue
            val key = clean.lowercase(Locale.US)
            if (seenLower.add(key)) {
                result.add(clean)
            }
        }
        return if (result.isEmpty()) listOf(trimmed) else result
    }

    private fun splitSegment(segment: String): List<String> {
        val trimmed = segment.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed.lowercase(Locale.US) in PROTECTED_COMPOUND_ARTISTS) {
            return listOf(trimmed)
        }

        val afterFeat = FEATURE_REGEX.split(trimmed)
        val out = ArrayList<String>(afterFeat.size * 2)
        for (part in afterFeat) {
            val cleanPart = part.trim()
            if (cleanPart.isEmpty()) continue
            if (cleanPart.lowercase(Locale.US) in PROTECTED_COMPOUND_ARTISTS) {
                out.add(cleanPart)
                continue
            }
            // Only split on commas/ampersands/slashes if the part itself is not protected.
            val subParts = PRIMARY_SPLIT_REGEX.split(cleanPart)
            for (sub in subParts) {
                val c = sub.trim()
                if (c.isNotEmpty()) out.add(c)
            }
        }
        return out
    }
}
