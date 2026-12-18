package app.hamta.messenger.ui.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hamta.messenger.R

/**
 * Font Awesome Free 6 (Solid, SIL OFL 1.1) as the app's icon set.
 *
 * Icons are glyphs of the real Font Awesome font instead of Material vectors:
 * the outlines are rounded and optically balanced with the Nunito UI text, and
 * the whole set costs one font file instead of hundreds of vector assets.
 */
val FontAwesomeSolid = FontFamily(Font(R.font.fa_solid_900))

/**
 * Font Awesome Free 6 Brands (SIL OFL 1.1).
 *
 * A few symbols (the Bluetooth rune, for example) only exist in the Brands
 * face, never in Solid. Rendering them with the Solid font shows an empty
 * "tofu" box, so [FaIcon] picks this family automatically for those glyphs.
 */
val FontAwesomeBrands = FontFamily(Font(R.font.fa_brands_400))

/** Code points that belong to [FontAwesomeBrands] instead of [FontAwesomeSolid]. */
private val BrandGlyphs: Set<String> = setOf(
    "\uF293" // bluetooth
)

private fun fontFamilyFor(glyph: String): FontFamily =
    if (glyph in BrandGlyphs) FontAwesomeBrands else FontAwesomeSolid

/** Glyph code points of the icons Hamta uses. */
object FaIcons {
    val Plus = "\uF067"
    val Close = "\uF00D"
    val Check = "\uF00C"
    val CheckCircle = "\uF058"
    val CircleExclamation = "\uF06A"
    val Gear = "\uF013"
    val ArrowsRotate = "\uF021"
    val TrashCan = "\uF2ED"
    val Qrcode = "\uF029"
    val City = "\uF64F"
    val UserPlus = "\uF234"
    val Users = "\uF0C0"
    val User = "\uF007"
    val Sitemap = "\uF0E8"
    val LocationDot = "\uF3C5"
    val LocationPin = "\uF041"
    val Map = "\uF279"
    val Compass = "\uF14E"
    val PenToSquare = "\uF044"
    val LayerGroup = "\uF5FD"
    val Camera = "\uF030"
    val Paperclip = "\uF0C6"
    val FileLines = "\uF15C"
    val File = "\uF15B"
    val Microphone = "\uF130"
    val MicrophoneSlash = "\uF131"
    val Play = "\uF04B"
    val Pause = "\uF04C"
    val PaperPlane = "\uF1D8"
    val ArrowLeft = "\uF060"
    val ArrowRight = "\uF061"
    val ArrowUp = "\uF062"
    val ArrowDown = "\uF063"
    val ChevronDown = "\uF078"
    val ChevronRight = "\uF054"
    val TowerBroadcast = "\uF519"
    /** Bluetooth rune — lives in the Brands face, see [BrandGlyphs]. */
    val Bluetooth = "\uF293"
    val Ban = "\uF05E"
    val Wifi = "\uF1EB"
    val Cloud = "\uF0C2"
    val Globe = "\uF0AC"
    val Plane = "\uF072"
    val Envelope = "\uF0E0"
    val Route = "\uF4D7"
    val Lock = "\uF023"
    val LockOpen = "\uF3C1"
    val Fingerprint = "\uF577"
    val DeleteLeft = "\uF55A"
    val Shield = "\uF3ED"
    val TriangleWarning = "\uF071"
    val Info = "\uF129"
    val CircleInfo = "\uF05A"
    val Bell = "\uF0F3"
    val PowerOff = "\uF011"
    val BatteryFull = "\uF240"
    val Download = "\uF019"
    val CircleDown = "\uF358"
    val Bookmark = "\uF02E"
    val Circle = "\uF111"
    val Link = "\uF0C1"
    val Share = "\uF064"
    val Bug = "\uF188"
    val Desktop = "\uF390"
    val Ethernet = "\uF796"
    val Copy = "\uF0C5"
    val Ellipsis = "\uF141"
    val Clock = "\uF017"
    val Star = "\uF005"
    val Heart = "\uF004"
    val Sun = "\uF185"
    val Moon = "\uF186"
    val Palette = "\uF53F"
    val Image = "\uF03E"
    val Images = "\uF302"
    val Expand = "\uF065"
    val Sliders = "\uF1DE"
    val Bolt = "\uF0E7"
    val Signal = "\uF012"
    val Eye = "\uF06E"
    val EyeSlash = "\uF070"
    val Key = "\uF084"
    val Comment = "\uF075"
    val Comments = "\uF086"
    val Note = "\uF249"
    val List = "\uF03A"
    val Search = "\uF002"
    val Pencil = "\uF303"
    val VolumeHigh = "\uF028"
    val VolumeXmark = "\uF6A9"
    val Stop = "\uF04D"
}

/**
 * Draw a Font Awesome glyph, tinted and optically centred.
 *
 * [glyph] comes from [FaIcons]; [size] is the square box the icon occupies.
 */
@Composable
fun FaIcon(
    glyph: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    size: Dp = 22.dp,
    glyphScale: Float = 0.92f
) {
    val semanticsModifier = if (contentDescription == null) {
        modifier
    } else {
        modifier.semantics { this.contentDescription = contentDescription }
    }
    Box(
        modifier = semanticsModifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = glyph,
            color = tint,
            style = TextStyle(fontFamily = fontFamilyFor(glyph), fontSize = (size.value * glyphScale).sp),
            maxLines = 1
        )
    }
}

/** Same as [FaIcon] but with an explicit font size instead of a box size. */
@Composable
fun FaIconText(
    glyph: String,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    fontSize: TextUnit = 18.sp
) {
    val semanticsModifier = if (contentDescription == null) {
        modifier
    } else {
        modifier.semantics { this.contentDescription = contentDescription }
    }
    Text(
        text = glyph,
        modifier = semanticsModifier,
        color = tint,
        style = TextStyle(fontFamily = fontFamilyFor(glyph), fontSize = fontSize),
        maxLines = 1
    )
}
