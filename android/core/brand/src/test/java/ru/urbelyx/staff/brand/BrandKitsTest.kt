package ru.urbelyx.staff.brand

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Наборы проверяются все сразу, какой бы ни собирался: неполный набор иначе узнали бы только при выпуске. */
class BrandKitsTest {
    private val kits = File("src").listFiles { dir -> File(dir, "res").isDirectory }!!.sortedBy { it.name }
    private fun kit(name: String) = kits.single { it.name == name }
    private fun File.value(tag: String) = Regex("<$tag\">([^<]+)<").find(File(this, "res/values/brand.xml").readText())?.groupValues?.get(1)

    @Test fun everyKitHasNameIconsAndColour() {
        assertEquals(listOf("urbelyx", "yadro"), kits.map { it.name })
        val files = listOf("drawable/ic_stat_brand", "drawable/ic_staff_launcher_foreground", "drawable/ic_staff_launcher_monochrome",
            "mipmap-anydpi-v26/ic_launcher", "mipmap-anydpi-v26/ic_launcher_round")
        kits.forEach { kit ->
            files.forEach { assertTrue("${kit.name}: нет $it", File(kit, "res/$it.xml").isFile) }
            assertTrue("${kit.name}: нет цвета уведомления", kit.value("color name=\"staff_brand_notification").orEmpty().startsWith("#"))
        }
    }

    @Test fun theNameUnderTheIconIsTheNameInTheTexts() = kits.forEach { kit ->
        val code = File(kit, "java/ru/urbelyx/staff/brand/Brand.kt").readText()
        val name = Regex("const val NAME = \"(.+)\"").find(code)!!.groupValues[1]
        assertEquals(kit.name, name, kit.value("string name=\"staff_brand_name"))
        assertTrue("${kit.name}: в предложении другое название", name in Regex("const val IN_TEXT = \"(.+)\"").find(code)!!.groupValues[1])
    }

    /** Одноцветные значки: только силуэт. Полупрозрачное и цветное Android всё равно зальёт одним цветом, и знак рассыплется. */
    @Test fun oneColourIconsAreSolidWhite() = kits.forEach { kit ->
        listOf("ic_stat_brand", "ic_staff_launcher_monochrome").forEach { icon ->
            val colours = Regex("Color=\"(#[0-9A-Fa-f]+)\"").findAll(File(kit, "res/drawable/$icon.xml").readText()).map { it.groupValues[1].uppercase() }.toSet()
            assertTrue("${kit.name}/$icon: $colours", colours.isNotEmpty() && colours.all { it == "#FFFFFF" || it == "#FFFFFFFF" })
        }
    }

    @Test fun yadroLogoIsReadyForBothThemes() {
        listOf("light", "dark").forEach { assertTrue(File(kit("yadro"), "res/drawable/brand_logo_$it.xml").isFile) }
    }

    /** Название в тексте для людей — только из набора: иначе в «Ядре» снова появится «Urbelyx». */
    @Test fun screensTakeTheNameFromTheKit() {
        val notForPeople = listOf("UrbelyxSignIn", "MessagingService", "Urbelyx Staff Android", "contentDescription = \"Urbelyx\"")
        val found = File("../..").walk().onEnter { it.name !in setOf("build", "brand", ".gradle") }
            .filter { it.isFile && "/src/main/" in it.path.replace('\\', '/') && it.extension in setOf("kt", "xml") }
            .flatMap { file ->
                val code = file.readText().replace(Regex("(?ms)^\\s*/\\*.*?\\*/|<!--.*?-->"), "").lines().map { if (file.extension == "kt") it.replace(Regex("(^|\\s)//.*$"), "") else it }
                code.filter { line -> Regex("\"[^\"]*Urbelyx|>[^<]*Urbelyx").containsMatchIn(line) && notForPeople.none { it in line } }.map { "${file.name}: ${it.trim()}" }
            }.toList()
        assertEquals("Название берите из Brand.NAME или Brand.IN_TEXT", emptyList<String>(), found)
    }
}
