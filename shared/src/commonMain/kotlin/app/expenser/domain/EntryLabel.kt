package app.expenser.domain

/** The two text lines of an entry in a list. */
data class EntryLabel(val title: String, val subtitle: String?) {
    companion object {
        /**
         * The description over "Parent › Category". Without a description, or with one that says the same, the category becomes the title,
         * and only its parent (if any) is left for the second line, so no name is shown twice.
         */
        fun of(description: String, category: String?, parent: String?): EntryLabel =
            if (description.isBlank() || description.trim().equals(category, ignoreCase = true)) {
                EntryLabel(category.orEmpty(), parent)
            } else {
                EntryLabel(description, listOfNotNull(parent, category).joinToString(" › ").ifEmpty { null })
            }
    }
}
