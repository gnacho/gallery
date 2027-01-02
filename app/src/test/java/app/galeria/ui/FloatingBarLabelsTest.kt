package app.galeria.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextPainter
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.galeria.data.MediaItem
import kotlin.math.roundToInt
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The names of the floating bars and of Create, whole on a narrow screen with the font that the user chose. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es-w400dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FloatingBarLabelsTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<GalleryVisualTestActivity>()

    private var width by mutableStateOf(400)
    private var fontScale by mutableStateOf(1f)

    private val photo = MediaItem(1, "content://media/external/images/media/1", "a.jpg", "image/jpeg", 1)

    @Test
    fun theBottomBarShowsItsNamesWhole() = assertWhole("Fotos", "Álbumes", "Crear") {
        GalleryBottomBar(GalleryDestination.Albums, {}, {})
    }

    @Test
    fun theViewerShowsItsNamesWhole() = assertWhole("Favorito", "Editar", "Detalles") { Viewer(photo) }

    @Test
    fun theViewerOfAVideoShowsItsNamesWhole() =
        assertWhole("Favorito", "Recortar", "Detalles") { Viewer(photo.copy(mimeType = "video/mp4")) }

    @Test
    fun theSelectionShowsItsNamesWhole() = assertWhole("Compartir", "Comparar", "Crear", "Borrar") {
        SelectionBar(listOf(photo, photo.copy(id = 2)), {}, {}, {}, {})
    }

    @Test
    fun theBarsShowTheirNamesWholeInEnglish() {
        RuntimeEnvironment.setQualifiers("+en")
        composeRule.activityRule.scenario.recreate()
        assertWhole("Photos", "Albums", "Create", "Favorite", "Edit", "Details", "Share", "Compare", "Create", "Delete") {
            Column {
                GalleryBottomBar(GalleryDestination.Albums, {}, {})
                Viewer(photo)
                SelectionBar(listOf(photo, photo.copy(id = 2)), {}, {}, {}, {})
            }
        }
    }

    /** As long as in the languages with the longest words, such as German. */
    @Test
    fun theBarsShowLongNamesWhole() {
        val names = arrayOf("Bearbeiten", "Informationen", "Zuschneiden", "Vergleichen")
        assertWhole(*names) {
            FloatingBar {
                names.forEach { name -> BarItem(GalleryIcons.Edit, name, Color.White) { this } }
            }
        }
    }

    @Test
    fun createShowsLongNamesWithoutSplittingThem() {
        val names = listOf(
            "Bild bearbeiten", "Stapelbearbeitung", "Collage erstellen", "Sofortbild",
            "Video erstellen", "Diashow abspielen", "Video zuschneiden",
        )
        show { CreationTiles(true, names) {} }
        forEachSize { size ->
            if (width >= 360 && fontScale <= 1.15f) {
                val tiles = layouts()
                assertEquals(names, tiles.map { it.second.layoutInput.text.text })
                tiles.forEach { (_, layout) -> assertNotSplit(layout, size) }
            }
        }
    }

    @Test
    fun theRoundOptionsOfTheEditorsDoNotSplitWords() {
        show {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                EditorTool.entries.forEach { RoundOption(it.icon, composeRule.activity.getString(it.labelRes), false) {} }
                Adjustment.entries.forEach { RoundOption(it.icon, composeRule.activity.getString(it.labelRes), false) {} }
                listOf(app.galeria.R.string.frame_instant, app.galeria.R.string.template_classic, app.galeria.R.string.intensity).forEach {
                    RoundOption(GalleryIcons.Border, composeRule.activity.getString(it), false) {}
                }
            }
        }
        forEachSize { size -> layouts().forEach { (_, layout) -> assertNotSplit(layout, size) } }
    }

    @Test
    fun createHasFourColumnsOrThreeAndDoesNotSplitWords() {
        show { CreateScreen(emptyList(), null, { _, _ -> }, {}, {}, {}) }
        val names = Creation.entries.map { composeRule.activity.getString(it.labelRes) }

        forEachSize { size ->
            val tiles = layouts().filter { it.second.layoutInput.text.text in names }
            tiles.forEach { (_, layout) ->
                assertNotSplit(layout, size)
                assertTrue(layout.lineCount <= 3, "${layout.layoutInput.text} at $size")
            }
            val top = tiles.first().first.boundsInRoot.top
            val columns = tiles.count { it.first.boundsInRoot.top == top }
            assertEquals(if (fontScale <= 1.15f) 4 else columns.coerceIn(3, 4), columns, "Columns at $size")
        }
    }

    @Composable
    private fun Viewer(item: MediaItem) = OnDark { ViewerBar(item, true, {}, {}, {}, {}, {}) }

    private fun assertWhole(vararg names: String, content: @Composable () -> Unit) {
        show(content)
        forEachSize { size ->
            val shown = layouts()
            assertEquals(names.toList(), shown.map { it.second.layoutInput.text.text })
            val screen = composeRule.onNodeWithTag(ROOT).captureToImage().toPixelMap()
            shown.forEach { (node, layout) ->
                val name = "${layout.layoutInput.text} at $size"
                assertEquals(1, layout.lineCount, name)
                assertFalse(layout.hasVisualOverflow || layout.isLineEllipsized(0), "$name does not fit")
                // The same text drawn on its own: what it has and the screen does not was cut by a shape.
                val whole = ImageBitmap(layout.size.width, layout.size.height)
                TextPainter.paint(Canvas(whole), layout)
                val ink = whole.toPixelMap()
                val left = node.positionInRoot.x.roundToInt()
                val top = node.positionInRoot.y.roundToInt()
                var missing = 0
                for (y in 0 until ink.height) for (x in 0 until ink.width) {
                    if (ink[x, y].alpha > 0.9f && screen[left + x, top + y].brightest() < 0.6f) missing++
                }
                assertEquals(0, missing, "Pixels cut from $name")
            }
        }
    }

    private fun Color.brightest() = maxOf(red, green, blue)

    private fun assertNotSplit(layout: TextLayoutResult, size: String) {
        val text = layout.layoutInput.text.text
        // Not hasVisualOverflow, which compares with the width there was and not with the one that the lines need.
        for (line in 0 until layout.lineCount) {
            val needed = layout.getLineRight(line) - layout.getLineLeft(line)
            assertTrue(needed <= layout.size.width + 1, "$text needs $needed of ${layout.size} at $size")
        }
        assertFalse(layout.didOverflowHeight, "$text does not fit at $size")
        for (line in 1 until layout.lineCount) {
            assertEquals(' ', text[layout.getLineStart(line) - 1], "$text is split at $size")
        }
    }

    private fun show(content: @Composable () -> Unit) = composeRule.setContent {
        GalleryTheme(darkTheme = true) {
            CompositionLocalProvider(LocalDensity provides Density(3f, fontScale)) {
                key(width, fontScale) { Box(Modifier.requiredWidth(width.dp).testTag(ROOT)) { content() } }
            }
        }
    }

    private fun forEachSize(check: (String) -> Unit) {
        for (width in listOf(320, 360, 400)) for (scale in listOf(1f, 1.15f, 1.3f, 1.5f)) {
            composeRule.runOnUiThread {
                this.width = width
                fontScale = scale
            }
            composeRule.waitForIdle()
            check("$width dp and $scale")
        }
    }

    private fun layouts(): List<Pair<SemanticsNode, TextLayoutResult>> = composeRule
        .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult) and hasAnyAncestor(hasTestTag(ROOT)), useUnmergedTree = true)
        .fetchSemanticsNodes()
        .map { node ->
            val results = mutableListOf<TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
            node to results.single()
        }

    private companion object {
        const val ROOT = "root"
    }
}
