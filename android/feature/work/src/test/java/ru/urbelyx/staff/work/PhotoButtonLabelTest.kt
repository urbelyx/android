package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.urbelyx.staff.design.R
import ru.urbelyx.staff.design.ui.SecondaryButton

/**
 * Кнопка выбора фото в отчёте занимает половину строки (~167 dp на телефоне 411 dp, высота 50 dp).
 * Подпись «Фото выбраны: 2 · изменить» переносилась, и вторая строка обрезалась краем кнопки.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class PhotoButtonLabelTest {
    @get:Rule val compose = createComposeRule()

    @Test fun selectedPhotosLabelFitsOnOneLine() {
        var label = ""
        compose.setContent {
            label = stringResource(R.string.staff_selected_photos, 8)
            Box(Modifier.width(167.dp)) { SecondaryButton(label, onClick = {}, height = 50.dp, modifier = Modifier.testTag("photos")) }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(label).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        assertEquals("подпись «$label» не помещается в одну строку", 1, layouts.first().lineCount)
    }
}
