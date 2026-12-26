package dev.efah.nextbox.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/** Line icons drawn on a 24×24 grid (no icon library, to keep the APK small). */
object NbIcons {
    private fun stroke(name: String, vararg paths: String, width: Float = 1.8f): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            for (d in paths) {
                addPath(
                    pathData = addPathNodes(d),
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = width,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    private fun fill(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            for (d in paths) addPath(pathData = addPathNodes(d), fill = SolidColor(Color.Black))
        }.build()

    val Home = stroke("home", "M4 10.5 12 4l8 6.5V19a1 1 0 0 1-1 1h-4.5v-5.5h-5V20H5a1 1 0 0 1-1-1z")
    val Globe = stroke(
        "globe",
        "M12 3.5a8.5 8.5 0 1 0 0 17a8.5 8.5 0 1 0 0-17",
        "M3.5 12h17",
        "M12 3.5c2.5 2.6 3.6 5.4 3.6 8.5s-1.1 5.9-3.6 8.5",
        "M12 3.5C9.5 6.1 8.4 8.9 8.4 12s1.1 5.9 3.6 8.5",
    )
    /** services reachable through a node (the unlock check): a screen with a play mark */
    val Tv = stroke("tv", "M4.5 5h15A1.5 1.5 0 0 1 21 6.5v9a1.5 1.5 0 0 1-1.5 1.5h-15A1.5 1.5 0 0 1 3 15.5v-9A1.5 1.5 0 0 1 4.5 5z", "M10 8.5v5l4-2.5z", "M8 20h8")
    val Activity = stroke("activity", "M3 12h4l3-7 4 14 3-7h4")
    val Settings = stroke(
        "settings",
        "M4 7h9M17 7h3M4 12h3M11 12h9M4 17h11M19 17h1",
        "M17 7a2 2 0 1 1-4 0a2 2 0 1 1 4 0",
        "M11 12a2 2 0 1 1-4 0a2 2 0 1 1 4 0",
        "M19 17a2 2 0 1 1-4 0a2 2 0 1 1 4 0",
    )
    val Bolt = stroke("bolt", "M13 3 5 13.5h6L10 21l8-10.5h-6z")
    val Star = stroke("star", "M12 3.5l2.6 5.3 5.9.9-4.2 4.1 1 5.8L12 16.9l-5.3 2.7 1-5.8-4.2-4.1 5.9-.9z")
    /** the star a favourite carries: filled */
    val StarFilled = fill("star-filled", "M12 3.5l2.6 5.3 5.9.9-4.2 4.1 1 5.8L12 16.9l-5.3 2.7 1-5.8-4.2-4.1 5.9-.9z")
    val Download = stroke("download", "M12 4v11", "M7 10l5 5 5-5", "M5 20h14")
    // clearing results: an eraser on a line (as NextBox for Windows)
    val Eraser = stroke("eraser", "M7 20h13", "M4.6 13.4 13.4 4.6a2 2 0 0 1 2.8 0l3.2 3.2a2 2 0 0 1 0 2.8L11 19H8.2l-3.6-3.6a1.4 1.4 0 0 1 0-2z", "M9 9l6 6")
    val Warning = stroke("warning", "M12 4 2.5 20h19z", "M12 10v4.5", "M12 17.2v.3")
    val Down = stroke("down", "M12 5v14", "M6 13l6 6 6-6")
    val EyeOff = stroke("eye-off", "M3 3l18 18", "M10.6 6.1A9.6 9.6 0 0 1 12 6c6 0 9.5 6 9.5 6a17 17 0 0 1-2.6 3.3", "M6.4 7.4C3.9 9.1 2.5 12 2.5 12S6 18 12 18c1.6 0 3-.4 4.2-1", "M9.9 9.9a3 3 0 0 0 4.2 4.2")
    val Search = stroke("search", "M11 4.5a6.5 6.5 0 1 0 0 13a6.5 6.5 0 1 0 0-13", "M16 16l4 4")
    val Trash = stroke("trash", "M5 7h14", "M10 11v6M14 11v6", "M6 7l1 12a2 2 0 0 0 2 2h6a2 2 0 0 0 2-2l1-12", "M9 7V4h6v3")
    val Scan = stroke("scan", "M4 8V5a1 1 0 0 1 1-1h3M16 4h3a1 1 0 0 1 1 1v3M20 16v3a1 1 0 0 1-1 1h-3M8 20H5a1 1 0 0 1-1-1v-3M7 12h10")
    val Plus = stroke("plus", "M12 5v14M5 12h14", width = 2.2f)
    val Minus = stroke("minus", "M5 12h14", width = 2.2f)
    val Check = stroke("check", "m5 12.5 4.5 4.5L19 7.5", width = 2.4f)
    val Back = stroke("back", "M19 12H5M11 6l-6 6 6 6", width = 2f)
    val Refresh = stroke("refresh", "M20 12a8 8 0 1 1-2.4-5.7M20 4v5h-5")
    val Chevron = stroke("chevron", "m9 6 6 6-6 6", width = 2f)
    val ChevronDown = stroke("chevron-down", "m6 9 6 6 6-6", width = 2f)
    // the three states of a sort (Sorting.icon)
    val SortNone = stroke("sort-none", "M8 5v14M4.5 8.5 8 5l3.5 3.5", "M16 19V5M12.5 15.5 16 19l3.5-3.5", width = 2f)
    val SortAsc = stroke("sort-asc", "M7 4v16M3.5 16.5 7 20l3.5-3.5", "M13 6h4M13 11h6M13 16h8", width = 2f)
    val SortDesc = stroke("sort-desc", "M7 4v16M3.5 16.5 7 20l3.5-3.5", "M13 6h8M13 11h6M13 16h4", width = 2f)
    val Clipboard = stroke("clipboard", "M8 4.5H6.5a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h11a2 2 0 0 0 2-2v-12a2 2 0 0 0-2-2H16", "M9 3.5h6v3H9z")
    val Rss = stroke("rss", "M5 12a7 7 0 0 1 7 7", "M5 5a14 14 0 0 1 14 14", "M5.5 18.5h.01", width = 2f)
    val Folder = stroke("folder", "M3.5 7a2 2 0 0 1 2-2h4l2 2h7a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2z")
    val Close = stroke("close", "M6 6l12 12M18 6 6 18", width = 2f)
    val Power = stroke("power", "M12 3v8", "M7.5 6.5a7 7 0 1 0 9 0")
    val Swap = stroke("swap", "M4 8h13l-3.5-3.5", "M20 16H7l3.5 3.5")
    val Route = stroke("route", "M6 21a2.5 2.5 0 1 0 0-5 2.5 2.5 0 0 0 0 5z", "M18 8a2.5 2.5 0 1 0 0-5 2.5 2.5 0 0 0 0 5z", "M8.5 18.5H13a3 3 0 0 0 3-3V11")
    val Apps = stroke("apps", "M4 4h6v6H4z", "M14 4h6v6h-6z", "M4 14h6v6H4z", "M14 14h6v6h-6z")
    val Bell = stroke("bell", "M6 16v-5a6 6 0 1 1 12 0v5l1.5 2h-15z", "M10 20.5a2 2 0 0 0 4 0")
    val Archive = stroke("archive", "M4 8h16v11a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1z", "M3 4h18v4H3z", "M10 12h4")
    val Info = stroke("info", "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z", "M12 11v5", "M12 8h.01")
    val Help = stroke("help", "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z", "M9.6 9.4a2.5 2.5 0 1 1 3.5 2.3c-.7.3-1.1.9-1.1 1.6v.5", "M12 16.9h.01", width = 1.7f)
    val Edit = stroke("edit", "M4 20h4L19 9l-4-4L4 16z", "M13.5 6.5l4 4")
    val Qr = stroke("qr", "M4 4h6v6H4z", "M14 4h6v6h-6z", "M4 14h6v6H4z", "M14 14h2v2h-2z", "M18 18h2v2h-2z", "M14 18h2")
    val Chain = stroke("chain", "M5 14a2 2 0 1 0 0-4 2 2 0 0 0 0 4z", "M12 14a2 2 0 1 0 0-4 2 2 0 0 0 0 4z", "M19 14a2 2 0 1 0 0-4 2 2 0 0 0 0 4z", "M7 12h3M14 12h3")
    val CheckBox = stroke("checkbox", "M4 8a4 4 0 0 1 4-4h8a4 4 0 0 1 4 4v8a4 4 0 0 1-4 4H8a4 4 0 0 1-4-4z", "m8 12 3 3 5-6")
    val Sort = stroke("sort", "M7 4v16M3.5 16.5 7 20l3.5-3.5", "M13 6h8M13 11h6M13 16h4")
    val Copy = stroke("copy", "M9 9h10a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H9a1 1 0 0 1-1-1V10a1 1 0 0 1 1-1z", "M16 9V5a1 1 0 0 0-1-1H5a1 1 0 0 0-1 1v10a1 1 0 0 0 1 1h3")
    val Layers = stroke("layers", "M12 4l8 4-8 4-8-4z", "M4 12l8 4 8-4", "M4 16l8 4 8-4")
    val Link = stroke("link", "M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1", "M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1")
    val Phone = stroke("phone", "M8 3h8a1 1 0 0 1 1 1v16a1 1 0 0 1-1 1H8a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z", "M11 18h2")
    val Grip = fill(
        "grip",
        "M9 4.5a1.5 1.5 0 1 1 0 3a1.5 1.5 0 1 1 0-3z", "M15 4.5a1.5 1.5 0 1 1 0 3a1.5 1.5 0 1 1 0-3z",
        "M9 10.5a1.5 1.5 0 1 1 0 3a1.5 1.5 0 1 1 0-3z", "M15 10.5a1.5 1.5 0 1 1 0 3a1.5 1.5 0 1 1 0-3z",
        "M9 16.5a1.5 1.5 0 1 1 0 3a1.5 1.5 0 1 1 0-3z", "M15 16.5a1.5 1.5 0 1 1 0 3a1.5 1.5 0 1 1 0-3z",
    )
    val More = fill(
        "more",
        "M12 3.2a1.8 1.8 0 1 1 0 3.6a1.8 1.8 0 1 1 0-3.6z",
        "M12 10.2a1.8 1.8 0 1 1 0 3.6a1.8 1.8 0 1 1 0-3.6z",
        "M12 17.2a1.8 1.8 0 1 1 0 3.6a1.8 1.8 0 1 1 0-3.6z",
    )
    // 3.0
    val File = stroke("file", "M7 3h7l5 5v13H7z", "M14 3v5h5")
    val Cloud = stroke("cloud", "M7 18a4 4 0 0 1 0-8 6 6 0 0 1 11.5 1.5A3.5 3.5 0 0 1 18 18z")
    val Computer = stroke("computer", "M4 4h16a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z", "M8 20h8", "M12 16v4")
    val Bug = stroke("bug", "M12 8a5 5 0 0 1 5 5v2a5 5 0 0 1-10 0v-2a5 5 0 0 1 5-5z", "M9 5l1.5 3", "M15 5l-1.5 3", "M3 13h4", "M17 13h4", "M4 19l3-2", "M20 19l-3-2")
    val Upload = stroke("upload", "M12 19V5", "M6 11l6-6 6 6")
    val Send = stroke("send", "M4 12l16-8-6 16-3-7z")
    // the privacy notice: what NextBox does not do, what stays on the device
    val Shield = stroke("shield", "M12 3.5l7 2.6v5.4c0 4.3-2.9 7.5-7 9-4.1-1.5-7-4.7-7-9V6.1z")
    val Database = stroke("database", "M5 6.5c0-1.7 3.1-3 7-3s7 1.3 7 3-3.1 3-7 3-7-1.3-7-3z", "M5 6.5v11c0 1.7 3.1 3 7 3s7-1.3 7-3v-11", "M5 12c0 1.7 3.1 3 7 3s7-1.3 7-3")
    val Lock = stroke("lock", "M7 11h10a2 2 0 0 1 2 2v5a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2v-5a2 2 0 0 1 2-2z", "M8 11V8a4 4 0 0 1 8 0v3")
    val Sun = stroke("sun", "M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8z", "M12 2v2", "M12 20v2", "M2 12h2", "M20 12h2", "M5 5l1.5 1.5", "M17.5 17.5L19 19", "M19 5l-1.5 1.5", "M6.5 17.5L5 19")
    val Github = stroke("github", "M9 19c-4 1.5-4-2-6-2.5", "M15 22v-3.5a3 3 0 0 0-1-2.5c3-.5 6-1.5 6-6.5a5 5 0 0 0-1.5-3.5 4.5 4.5 0 0 0 0-3.5s-1-.5-3.5 1.5a12 12 0 0 0-6 0C6.5 2 5.5 2.500 5.500 2.500a4.500 4.500 0 0 0 0 3.500A5 5 0 0 0 4 9.500c0 5 3 6 6 6.500a3 3 0 0 0-1 2.500V22")
}
