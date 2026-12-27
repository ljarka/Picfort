package com.github.ljarka.picfort.core.ui.component

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Icons for code shared with iOS, which can't read Android's drawables. */
object PicfortIcons {
    val Cake: ImageVector by lazy { icon("Cake", CAKE) }
    val Repeat: ImageVector by lazy { icon("Repeat", REPEAT) }
    val Event: ImageVector by lazy { icon("Event", EVENT) }
    val School: ImageVector by lazy { icon("School", SCHOOL) }
    val ShoppingCart: ImageVector by lazy { icon("ShoppingCart", CART) }
    val PhotoCamera: ImageVector by lazy { icon("PhotoCamera", LENS, CAMERA) }
    val BarChart: ImageVector by lazy { icon("BarChart", BARS) }
    val Image: ImageVector by lazy { icon("Image", IMAGE) }
    val Location: ImageVector by lazy { icon("Location", LOCATION) }
    val Forum: ImageVector by lazy { icon("Forum", FORUM) }
    val PushPin: ImageVector by lazy { icon("PushPin", PUSH_PIN) }
    val PhotoFrame: ImageVector by lazy { icon("PhotoFrame", PHOTO_FRAME, fillType = PathFillType.EvenOdd) }
    val Favorite: ImageVector by lazy { icon("Favorite", FAVORITE) }
    val ChatBubble: ImageVector by lazy { icon("ChatBubble", CHAT_BUBBLE) }
    val QrCodeScanner: ImageVector by lazy { icon("QrCodeScanner", QR_CODE_SCANNER) }
    val Notifications: ImageVector by lazy { icon("Notifications", NOTIFICATIONS) }

    private fun icon(name: String, vararg paths: String, fillType: PathFillType = PathFillType.NonZero) =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply { paths.forEach { addPath(addPathNodes(it), fillType, fill = SolidColor(Color.Black)) } }.build()
}

private const val CAKE =
    "M12,6c1.11,0 2,-0.9 2,-2 0,-0.38 -0.1,-0.73 -0.29,-1.03L12,0l-1.71,2.97c-0.19,0.3 -0.29,0.65 " +
        "-0.29,1.03 0,1.1 0.9,2 2,2zM16.6,15.99l-1.07,-1.07 -1.08,1.07c-1.3,1.3 -3.58,1.31 -4.89,0l" +
        "-1.07,-1.07 -1.09,1.07C6.75,16.64 5.88,17 4.96,17c-0.73,0 -1.4,-0.23 -1.96,-0.61L3,21c0,0.55" +
        " 0.45,1 1,1h16c0.55,0 1,-0.45 1,-1v-4.61c-0.56,0.38 -1.23,0.61 -1.96,0.61 -0.92,0 -1.79,-0.36 " +
        "-2.44,-1.01zM18,9h-5L13,7h-2v2L6,9c-1.66,0 -3,1.34 -3,3v1.54c0,1.08 0.88,1.96 1.96,1.96 0.52,0" +
        " 1.02,-0.2 1.38,-0.57l2.14,-2.13 2.13,2.13c0.74,0.74 2.03,0.74 2.77,0l2.14,-2.13 2.13,2.13" +
        "c0.37,0.37 0.86,0.57 1.38,0.57 1.08,0 1.96,-0.88 1.96,-1.96L21,12c0.01,-1.66 -1.33,-3 -2.99,-3z"

private const val REPEAT =
    "M7,7h10v3l4,-4 -4,-4v3H5v6h2V7zM17,17H7v-3l-4,4 4,4v-3h12v-6h-2v4z"

private const val EVENT =
    "M17,12h-5v5h5v-5zM16,1v2H8V1H6v2H5c-1.11,0 -1.99,0.9 -1.99,2L3,19c0,1.1 0.89,2 2,2h14c1.1,0 2,-" +
        "0.9 2,-2V5c0,-1.1 -0.9,-2 -2,-2h-1V1h-2zM19,19H5V8h14v11z"

private const val SCHOOL =
    "M5,13.18v4L12,21l7,-3.82v-4L12,17l-7,-3.82zM12,3L1,9l11,6 9,-4.91V17h2V9L12,3z"

private const val LENS = "M12,12m-3.2,0a3.2,3.2 0,1 1,6.4 0a3.2,3.2 0,1 1,-6.4 0"

private const val CAMERA =
    "M9,2L7.17,4H4c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V6c0,-1.1 -0.9,-2 -2,-2h" +
        "-3.17L15,2H9zM12,17c-2.76,0 -5,-2.24 -5,-5s2.24,-5 5,-5 5,2.24 5,5 -2.24,5 -5,5z"

private const val BARS = "M4,19h4V9H4V19zM10,19h4V4h-4V19zM16,19h4v-7h-4V19z"

private const val CART =
    "M7,18c-1.1,0 -1.99,0.9 -1.99,2S5.9,22 7,22s2,-0.9 2,-2 -0.9,-2 -2,-2zM1,2v2h2l3.6,7.59 -" +
        "1.35,2.45c-0.16,0.28 -0.25,0.61 -0.25,0.96 0,1.1 0.9,2 2,2h12v-2H7.42c-0.14,0 -0.25,-0.1" +
        "1 -0.25,-0.25l0.03,-0.12 0.9,-1.63h7.45c0.75,0 1.41,-0.41 1.75,-1.03l3.58,-6.49c0.08,-0." +
        "14 0.12,-0.31 0.12,-0.48 0,-0.55 -0.45,-1 -1,-1H5.21l-0.94,-2H1zM17,18c-1.1,0 -1.99,0.9 " +
        "-1.99,2s0.89,2 1.99,2 2,-0.9 2,-2 -0.9,-2 -2,-2z"

private const val IMAGE =
    "M21,19V5c0,-1.1 -0.9,-2 -2,-2H5c-1.1,0 -2,0.9 -2,2v14c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2zM8.5," +
        "13.5l2.5,3.01L14.5,12l4.5,6H5l3.5,-4.5z"

private const val LOCATION =
    "M12,2C8.13,2 5,5.13 5,9c0,5.25 7,13 7,13s7,-7.75 7,-13c0,-3.87 -3.13,-7 -7,-7zM12,11.5c-1.38,0 -" +
        "2.5,-1.12 -2.5,-2.5s1.12,-2.5 2.5,-2.5 2.5,1.12 2.5,2.5 -1.12,2.5 -2.5,2.5z"

private const val PUSH_PIN =
    "M16,9V4l1,0c0.55,0 1,-0.45 1,-1v0c0,-0.55 -0.45,-1 -1,-1H7C6.45,2 6,2.45 6,3v0c0,0.55 0.45,1 1,1" +
        "l1,0v5c0,1.66 -1.34,3 -3,3h0v2h5.97v7l1,1l1,-1v-7H19v-2h0C17.34,12 16,10.66 16,9z"

private const val PHOTO_FRAME =
    "M4,2h16a2,2 0,0 1,2 2v11a2,2 0,0 1,-2 2H4a2,2 0,0 1,-2 -2V4a2,2 0,0 1,2 -2zM4.5,4.5v10h15v-10zM6" +
        ".5,12.5l3,-4 2.25,3 1.75,-2.25 3.5,3.25zM15,6a1.25,1.25 0,1 0,2.5 0a1.25,1.25 0,1 0,-2.5 0zM11,1" +
        "7h2v2h4v2H7v-2h4z"

private const val FAVORITE =
    "M12,21.35l-1.45,-1.32C5.4,15.36 2,12.28 2,8.5 2,5.42 4.42,3 7.5,3c1.74,0 3.41,0.81 4.5,2.09C13.0" +
        "9,3.81 14.76,3 16.5,3 19.58,3 22,5.42 22,8.5c0,3.78 -3.4,6.86 -8.55,11.54L12,21.35z"

private const val CHAT_BUBBLE =
    "M20,2L4,2c-1.1,0 -2,0.9 -2,2v18l4,-4h14c1.1,0 2,-0.9 2,-2L22,4c0,-1.1 -0.9,-2 -2,-2zM20,16L6,16l" +
        "-2,2L4,4h16v12z"

private const val FORUM =
    "M21,6h-2v9H6v2c0,0.55 0.45,1 1,1h11l4,4V7c0,-0.55 -0.45,-1 -1,-1zM17,12V3c0,-0.55 -0.45,-1 -1,-1" +
        "H3c-0.55,0 -1,0.45 -1,1v14l4,-4h10c0.55,0 1,-0.45 1,-1z"

private const val QR_CODE_SCANNER =
    "M9.5,6.5v3h-3v-3H9.5M11,5H5v6h6V5L11,5zM9.5,14.5v3h-3v-3H9.5M11,13H5v6h6V13L11,13zM17.5,6.5v3h-" +
        "3v-3H17.5M19,5h-6v6h6V5L19,5zM13,13h1.5v1.5H13V13zM14.5,14.5H16V16h-1.5V14.5zM16,13h1.5v1.5H16V" +
        "13zM13,16h1.5v1.5H13V16zM14.5,17.5H16V19h-1.5V17.5zM16,16h1.5v1.5H16V16zM17.5,14.5H19V16h-1.5V1" +
        "4.5zM17.5,17.5H19V19h-1.5V17.5zM22,7h-2V4h-3V2h5V7zM22,22v-5h-2v3h-3v2H22zM2,22h5v-2H4v-3H2V22z" +
        "M2,2v5h2V4h3V2H2z"

private const val NOTIFICATIONS =
    "M12,22c1.1,0 2,-0.9 2,-2h-4c0,1.1 0.89,2 2,2zM18,16v-5c0,-3.07 -1.64,-5.64 -4.5,-6.32L13.5,4c0,-0.83 " +
        "-0.67,-1.5 -1.5,-1.5s-1.5,0.67 -1.5,1.5v0.68C7.63,5.36 6,7.92 6,11v5l-2,2v1h16v-1l-2,-2z"
