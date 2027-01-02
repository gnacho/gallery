package app.galeria.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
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
import androidx.compose.material.icons.outlined.Folder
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
    val Photos = Icons.Outlined.Photo
    val Memories = Icons.Outlined.History
    val Create = Icons.Outlined.Add
    val Albums = Icons.Outlined.Folder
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
}
