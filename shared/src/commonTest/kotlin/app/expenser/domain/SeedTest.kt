package app.expenser.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SeedTest {
    @Test fun seedIdsAreUniqueUuidsAndParentsExist() {
        val ids = Seed.categories.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        val uuid = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
        assertTrue(ids.all { uuid.matches(it) })
        Seed.categories.mapNotNull { it.parentId }.forEach { assertTrue(it in ids) }
        // one level of sub-categories only
        val parents = Seed.categories.filter { it.parentId != null }.map { it.parentId }
        assertTrue(Seed.categories.filter { it.id in parents }.all { it.parentId == null })
        assertEquals(2, Seed.categories.count { it.kind == Kind.INCOME })
    }
}
