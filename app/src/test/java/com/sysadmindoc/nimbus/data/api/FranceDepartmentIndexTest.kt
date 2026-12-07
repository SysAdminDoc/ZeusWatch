package com.sysadmindoc.nimbus.data.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path

/** Looks points up in the outlines the app ships, not in a copy made for the test. */
class FranceDepartmentIndexTest {

    private var reads = 0
    private val index = FranceDepartmentIndex {
        reads++
        Files.newInputStream(packagedOutlines())
    }

    @Test
    fun `inland towns fall in their department`() {
        assertEquals(FranceDepartment("75", "Paris"), index.departmentAt(48.8566, 2.3522))
        assertEquals(FranceDepartment("86", "Vienne"), index.departmentAt(46.5802, 0.3404))
        assertEquals(FranceDepartment("79", "Deux-Sèvres"), index.departmentAt(46.3237, -0.4648))
        assertEquals("67", index.departmentAt(48.5734, 7.7521)?.code)
        assertEquals("74", index.departmentAt(45.9237, 6.8694)?.code)
    }

    @Test
    fun `Corsica answers with its lettered codes`() {
        assertEquals("2B", index.departmentAt(42.6973, 9.4509)?.code)
        assertEquals(FranceDepartment("2A", "Corse-du-Sud"), index.departmentAt(41.9192, 8.7386))
    }

    @Test
    fun `an enclave belongs to its own department, not the one around it`() {
        // Valréas is a piece of Vaucluse entirely inside Drôme.
        assertEquals(FranceDepartment("84", "Vaucluse"), index.departmentAt(44.3848, 4.9910))
    }

    @Test
    fun `islands fall in the department they belong to`() {
        assertEquals("29", index.departmentAt(48.0372, -4.8515)?.code) // Île de Sein
        assertEquals("56", index.departmentAt(47.3900, -2.9570)?.code) // Houat
        assertEquals("83", index.departmentAt(43.0000, 6.2000)?.code) // Porquerolles
        assertEquals("17", index.departmentAt(46.0120, -1.1740)?.code) // Île d'Aix
    }

    @Test
    fun `a place on the shore just outside the outline takes the nearest department`() {
        // Mont-Saint-Michel sits in the bay, nearer Manche than Ille-et-Vilaine.
        assertEquals("50", index.departmentAt(48.6361, -1.5115)?.code)
        // The port of Le Havre, on a quay the outline cuts off.
        assertEquals("76", index.departmentAt(49.4850, 0.1070)?.code)
        // Île Sainte-Marguerite off Cannes, an island the outline leaves out.
        assertEquals("06", index.departmentAt(43.5190, 7.0480)?.code)
    }

    @Test
    fun `places beyond the shore reach find nothing`() {
        assertNull("London", index.departmentAt(51.5074, -0.1278))
        assertNull("Andorra la Vella", index.departmentAt(42.5063, 1.5218))
        assertNull("Jersey", index.departmentAt(49.1868, -2.1090))
        assertNull("mid-Channel", index.departmentAt(50.2, -0.5))
    }

    @Test
    fun `a point far from France never reads the outlines`() {
        assertNull(index.departmentAt(40.7128, -74.0060))
        assertNull(index.departmentAt(-33.8688, 151.2093))

        assertEquals(0, reads)
    }

    @Test
    fun `the outlines are read once`() {
        index.departmentAt(48.8566, 2.3522)
        index.departmentAt(46.5802, 0.3404)

        assertEquals(1, reads)
    }

    private fun packagedOutlines(): Path {
        var candidate = Path.of(System.getProperty("user.dir")).toAbsolutePath()
        while (!Files.isDirectory(candidate.resolve("app/src/main"))) {
            candidate = candidate.parent ?: error("Could not locate repository root")
        }
        return candidate.resolve("app/src/main/assets/france_departments.json")
    }
}
