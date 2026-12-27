package com.team.phytoy.camera

/** Explicit links win. Only pre-link captures may use a unique, exact PhyToy filename pair. */
internal object PhotoPairs {
    data class File(val id: String, val name: String, val originalId: String? = null, val legacy: Boolean = false)

    private val capture = Regex("""PT_[0-9]{8}_[0-9]{6}_[0-9]{3}\.jpg""")

    fun resolve(files: List<File>): Map<String, String> {
        val byId = files.associateBy { it.id }
        val byName = files.groupBy { it.name }
        val claims = files.mapNotNull { it.originalId }.groupingBy { it }.eachCount()
        return buildMap {
            for (file in files) {
                if (file.name.endsWith("_ORIG.jpg", ignoreCase = true)) continue
                val target = if (file.originalId != null) {
                    if (claims[file.originalId] != 1) continue
                    byId[file.originalId] ?: continue
                } else {
                    if (!file.legacy || !capture.matches(file.name) || byName[file.name]?.size != 1) continue
                    val name = file.name.removeSuffix(".jpg") + "_ORIG.jpg"
                    val candidate = byName[name]?.singleOrNull() ?: continue
                    if (!candidate.legacy || candidate.id in claims) continue
                    candidate
                }
                if (target.name.endsWith("_ORIG.jpg", ignoreCase = true)) put(file.id, target.id)
            }
        }
    }
}
