package org.khorum.spektr.admin

import org.junit.jupiter.api.Test
import org.khorum.oss.spektr.admin.AdminPaths
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AdminPathsTest {

    @Test
    fun `reserved covers the Spektr prefix and everything under it`() {
        assertTrue(AdminPaths.isReserved("/_spektr"))
        assertTrue(AdminPaths.isReserved("/_spektr/anything"))
        assertTrue(AdminPaths.isReserved(AdminPaths.ENDPOINTS + "/reload"))
    }

    @Test
    fun `reserved does not cover look-alike or mock paths`() {
        assertFalse(AdminPaths.isReserved("/_spektrish"))
        assertFalse(AdminPaths.isReserved("/admin/endpoints/reload"))
        assertFalse(AdminPaths.isReserved("/api/_spektr"))
    }

    @Test
    fun `admin covers only the admin prefix`() {
        assertTrue(AdminPaths.isAdmin("/_spektr/admin"))
        assertTrue(AdminPaths.isAdmin("/_spektr/admin/endpoints/upload"))
        assertFalse(AdminPaths.isAdmin("/_spektr/other"))
        assertFalse(AdminPaths.isAdmin("/admin/endpoints/upload"))
    }
}
