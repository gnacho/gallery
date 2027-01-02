package app.galeria.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Compare
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.Grid4x4
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Slideshow
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Rotate90DegreesCcw
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.PhotoFilter
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.FilterFrames
import androidx.compose.material.icons.outlined.BrandingWatermark
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.Brightness7
import androidx.compose.material.icons.outlined.Brightness4
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.Colorize
import androidx.compose.material.icons.outlined.ChangeHistory
import androidx.compose.material.icons.outlined.FilterBAndW
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.BlurCircular
import androidx.compose.material.icons.outlined.BlurLinear
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.LineWeight
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.outlined.Opacity
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.HorizontalRule
import androidx.compose.material.icons.outlined.NorthEast
import androidx.compose.material.icons.outlined.Rectangle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CropSquare
import androidx.compose.material.icons.outlined.RoundedCorner
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material.icons.outlined.FilterNone
import androidx.compose.material.icons.outlined.Portrait
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.PathData
import androidx.compose.ui.graphics.vector.group

object GalleryIcons {
    val Back = Icons.AutoMirrored.Outlined.ArrowBack
    val Previous = Icons.AutoMirrored.Outlined.KeyboardArrowLeft
    val Forward = Icons.AutoMirrored.Outlined.KeyboardArrowRight
    val Remove = Icons.Outlined.Remove
    val GridHuge = Icons.Outlined.ViewAgenda
    val GridLarge = Icons.Outlined.GridView
    val GridMedium = Icons.Outlined.Apps
    val GridSmall = Icons.Outlined.Grid4x4
    val Pin = Icons.Outlined.PushPin
    val Panel = Icons.Outlined.Menu
    val Memories = Icons.Outlined.History
    val Create = Icons.Outlined.Add
    val Photo = Icons.Outlined.Photo
    val Video = Icons.Outlined.PlayArrow
    val Album = Icons.Outlined.Collections
    val Copy = Icons.Outlined.ContentCopy
    val Search = Icons.Outlined.Search
    val Close = Icons.Outlined.Close
    val Share = Icons.Outlined.Share
    val Favorite = Icons.Outlined.Favorite
    // The outlined style of Favorite is a solid heart too, the empty one is FavoriteBorder.
    val FavoriteBorder = Icons.Outlined.FavoriteBorder
    val Delete = Icons.Outlined.Delete
    val SelectAll = Icons.Outlined.SelectAll
    val More = Icons.Outlined.MoreVert
    val Sort = Icons.Outlined.SwapVert
    val Enlarge = Icons.Outlined.OpenInFull
    val Check = Icons.Filled.Check
    val Checked = Icons.Filled.CheckCircle
    val Details = Icons.Outlined.Info
    val Edit = Icons.Outlined.Edit
    val Slideshow = Icons.Outlined.Slideshow
    val Compare = Icons.Outlined.Compare
    val Wallpaper = Icons.Outlined.Wallpaper
    val Print = Icons.Outlined.Print
    val Map = Icons.Outlined.Place
    val Person = Icons.Outlined.Person
    val Private = Icons.Outlined.Lock
    val Restore = Icons.Outlined.Restore
    val Storage = Icons.Outlined.Storage
    val Settings = Icons.Outlined.Settings
    val Flip = Icons.Outlined.Flip
    val Crop = Icons.Outlined.Crop
    val Trim = Icons.Outlined.ContentCut
    val Text = Icons.Outlined.TextFields
    val Draw = Icons.Outlined.Brush
    val Ai = Icons.Outlined.AutoAwesome
    val Save = Icons.Outlined.Save
    val Visibility = Icons.Outlined.Visibility
    val VisibilityOff = Icons.Outlined.VisibilityOff
    val Rotate = Icons.Outlined.Rotate90DegreesCcw
    val Adjust = Icons.Outlined.Tune
    val Filters = Icons.Outlined.PhotoFilter
    val Mosaic = Icons.Outlined.GridOn
    val Border = Icons.Outlined.FilterFrames
    val Watermark = Icons.Outlined.BrandingWatermark
    val Brightness = Icons.Outlined.LightMode
    val Contrast = Icons.Outlined.Contrast
    val Highlights = Icons.Outlined.Brightness7
    val Shadows = Icons.Outlined.Brightness4
    val Saturation = Icons.Outlined.WaterDrop
    val Warmth = Icons.Outlined.Thermostat
    val Tint = Icons.Outlined.Colorize
    val Sharpness = Icons.Outlined.ChangeHistory
    val BlackAndWhite = Icons.Outlined.FilterBAndW
    val Undo = Icons.AutoMirrored.Outlined.Undo
    val Redo = Icons.AutoMirrored.Outlined.Redo
    val Sticker = Icons.Outlined.EmojiEmotions
    val Blur = Icons.Outlined.BlurOn
    val BlurCircular = Icons.Outlined.BlurCircular
    val BlurLinear = Icons.Outlined.BlurLinear
    val Palette = Icons.Outlined.Palette
    val LineSize = Icons.Outlined.LineWeight
    val ItemSize = Icons.Outlined.FormatSize
    val Turn = Icons.AutoMirrored.Outlined.RotateRight
    val Strength = Icons.Outlined.Opacity
    val Freehand = Icons.Outlined.Gesture
    val Line = Icons.Outlined.HorizontalRule
    val Arrow = Icons.Outlined.NorthEast
    val Rectangle = Icons.Outlined.Rectangle
    val Circle = Icons.Outlined.Circle
    val None = Icons.Outlined.Block
    val FrameSolid = Icons.Outlined.CropSquare
    val FrameRounded = Icons.Outlined.RoundedCorner
    val FrameLine = Icons.Outlined.CropFree
    val FrameDouble = Icons.Outlined.FilterNone
    val FrameInstant = Icons.Outlined.Portrait

    /** A tilted rubber on the line that it leaves. */
    val Eraser = materialIcon("Galeria.Eraser") {
        materialPath(pathFillType = PathFillType.EvenOdd) {
            moveTo(14.5f, 3f)
            lineTo(21f, 9.5f)
            lineTo(12.5f, 18f)
            lineTo(21f, 18f)
            lineTo(21f, 20f)
            lineTo(8f, 20f)
            lineTo(3f, 15f)
            lineTo(3f, 14.5f)
            close()
            moveTo(14.5f, 5.8f)
            lineTo(10.4f, 9.9f)
            lineTo(14.1f, 13.6f)
            lineTo(18.2f, 9.5f)
            close()
        }
    }

    /** A picture: hills below the sun. */
    val Photos = drawn("Photos") {
        materialPath(pathFillType = PathFillType.EvenOdd) {
            card(2.5f, 3.5f, 21.5f, 20.5f, 3.6f)
            circle(7.6f, 8.4f, 1.7f)
            hills()
        }
    }

    /** A pile seen from the front. */
    val Albums = drawn("Albums") {
        materialPath { card(2.5f, 7.5f, 21.5f, 21f, 3.6f) }
        materialPath { card(4.5f, 3.5f, 19.5f, 5.5f, 1f) }
    }

    /** A new picture over the ones there are. */
    val Creations = drawn("Creations") {
        behind { materialPath { card(2.5f, 4f, 17f, 17f, 3f) } }
        materialPath(pathFillType = PathFillType.EvenOdd) {
            card(7f, 8f, 22f, 21f, 3.4f)
            plus(14.5f, 14.5f, 3.4f, 0.95f)
        }
    }

    val CreateEdit = drawn("CreateEdit") {
        materialPath(fillAlpha = SOFT) { card(3f, 5f, 19f, 21f, 3.4f) }
        materialPath {
            // A pencil over the corner of the picture.
            moveTo(8f, 16f)
            lineTo(8.9f, 11.9f)
            lineTo(17.6f, 3.2f)
            arcToRelative(1.5f, 1.5f, 0f, false, true, 2.1f, 0f)
            lineToRelative(1.1f, 1.1f)
            arcToRelative(1.5f, 1.5f, 0f, false, true, 0f, 2.1f)
            lineTo(12.1f, 15.1f)
            close()
        }
    }

    val CreateBatch = drawn("CreateBatch") {
        materialPath(fillAlpha = SOFT) {
            card(7f, 2.5f, 17f, 4.3f, 0.9f)
            card(5f, 5.3f, 19f, 7.1f, 0.9f)
        }
        materialPath(pathFillType = PathFillType.EvenOdd) {
            card(3f, 8.2f, 21f, 21.5f, 3.4f)
            card(6.5f, 11.6f, 17.5f, 12.8f, 0.6f)
            card(6.5f, 16.8f, 17.5f, 18f, 0.6f)
        }
        materialPath {
            circle(14.5f, 12.2f, 1.9f)
            circle(9.5f, 17.4f, 1.9f)
        }
    }

    val CreateCollage = drawn("CreateCollage") {
        materialPath {
            card(3f, 3f, 10.5f, 13.5f, 2f)
            card(12f, 10.5f, 21f, 21f, 2f)
        }
        materialPath(fillAlpha = SOFT) {
            card(12f, 3f, 21f, 9f, 2f)
            card(3f, 15f, 10.5f, 21f, 2f)
        }
    }

    val CreateInstant = drawn("CreateInstant") {
        behind { materialPath(fillAlpha = SOFT) { card(2.5f, 3.5f, 16f, 18f, 2f) } }
        materialPath(pathFillType = PathFillType.EvenOdd) {
            card(7f, 8f, 21f, 22f, 2f)
            card(9f, 10f, 19f, 17.6f, 0.8f)
        }
        materialPath(fillAlpha = SOFT) {
            moveTo(9f, 17.6f)
            lineTo(12.4f, 13f)
            lineTo(14.6f, 15.8f)
            lineTo(16.2f, 14.2f)
            lineTo(19f, 17.6f)
            close()
        }
    }

    val CreateVideo = drawn("CreateVideo") {
        materialPath(fillAlpha = SOFT) {
            card(2.5f, 5f, 6f, 19f, 1.4f)
            card(18f, 5f, 21.5f, 19f, 1.4f)
        }
        materialPath(pathFillType = PathFillType.EvenOdd) {
            card(5f, 4f, 19f, 20f, 3f)
            play(12.3f, 12f, 3.2f)
        }
    }

    val CreateSlideshow = drawn("CreateSlideshow") {
        materialPath(pathFillType = PathFillType.EvenOdd) {
            card(2.5f, 3.5f, 21.5f, 16.5f, 3f)
            play(12.3f, 10f, 3f)
        }
        materialPath { card(4f, 19f, 11f, 21f, 1f) }
        materialPath(fillAlpha = SOFT) {
            card(12.2f, 19f, 15.4f, 21f, 1f)
            card(16.6f, 19f, 19.8f, 21f, 1f)
        }
    }

    val CreateTrim = drawn("CreateTrim") {
        materialPath(fillAlpha = SOFT) { card(7.5f, 6f, 16.5f, 18f, 0.4f) }
        materialPath(pathFillType = PathFillType.EvenOdd) {
            card(2.5f, 4f, 7f, 20f, 2f)
            card(4.3f, 9.5f, 5.3f, 14.5f, 0.5f)
            card(17f, 4f, 21.5f, 20f, 2f)
            card(18.7f, 9.5f, 19.7f, 14.5f, 0.5f)
        }
        materialPath { card(11.3f, 3f, 12.7f, 21f, 0.7f) }
    }
}

/** For the parts of an icon that go behind in a lighter tone. */
private const val SOFT = 0.5f

private fun drawn(name: String, content: ImageVector.Builder.() -> ImageVector.Builder) =
    materialIcon("Galeria.$name") { content() }

/** What shows of a tilted card behind another one, with a gap between both. */
private fun ImageVector.Builder.behind(content: ImageVector.Builder.() -> ImageVector.Builder) =
    group(clipPathData = PathData { moveTo(0f, 0f); lineTo(24f, 0f); lineTo(24f, 6.6f); lineTo(5.6f, 6.6f); lineTo(5.6f, 24f); lineTo(0f, 24f); close() }) {
        group(rotate = -9f, pivotX = 9.5f, pivotY = 10.5f) { content() }
    }

private fun PathBuilder.card(left: Float, top: Float, right: Float, bottom: Float, radius: Float) {
    moveTo(left + radius, top)
    lineTo(right - radius, top)
    arcToRelative(radius, radius, 0f, false, true, radius, radius)
    lineTo(right, bottom - radius)
    arcToRelative(radius, radius, 0f, false, true, -radius, radius)
    lineTo(left + radius, bottom)
    arcToRelative(radius, radius, 0f, false, true, -radius, -radius)
    lineTo(left, top + radius)
    arcToRelative(radius, radius, 0f, false, true, radius, -radius)
    close()
}

private fun PathBuilder.circle(x: Float, y: Float, radius: Float) =
    card(x - radius, y - radius, x + radius, y + radius, radius)

private fun PathBuilder.plus(x: Float, y: Float, arm: Float, half: Float) {
    moveTo(x - half, y - arm)
    lineTo(x + half, y - arm)
    lineTo(x + half, y - half)
    lineTo(x + arm, y - half)
    lineTo(x + arm, y + half)
    lineTo(x + half, y + half)
    lineTo(x + half, y + arm)
    lineTo(x - half, y + arm)
    lineTo(x - half, y + half)
    lineTo(x - arm, y + half)
    lineTo(x - arm, y - half)
    lineTo(x - half, y - half)
    close()
}

private fun PathBuilder.play(x: Float, y: Float, size: Float) {
    moveTo(x - size * 0.8f, y - size)
    lineTo(x + size, y)
    lineTo(x - size * 0.8f, y + size)
    close()
}

private fun PathBuilder.hills() {
    moveTo(5f, 17.6f)
    lineTo(9.6f, 12.2f)
    lineTo(12.4f, 15.2f)
    lineTo(15.6f, 11f)
    lineTo(19f, 15.4f)
    lineTo(19f, 17.6f)
    close()
}
