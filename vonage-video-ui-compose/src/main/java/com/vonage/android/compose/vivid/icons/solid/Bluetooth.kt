@file:Suppress("MaxLineLength")
package com.vonage.android.compose.vivid.icons.solid

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import com.vonage.android.compose.vivid.icons.VividIcons

public val VividIcons.Solid.Bluetooth: ImageVector
    get() {
        val current = _bluetoothSolid
        if (current != null) return current

        return ImageVector.Builder(
            name = "VividIcons.Solid.Bluetooth",
            defaultWidth = 24.0.dp,
            defaultHeight = 24.0.dp,
            viewportWidth = 24.0f,
            viewportHeight = 24.0f,
        ).apply {
            // M11.02 1.13 a1.5 1.5 0 0 1 1.58 .23 l5.9 5.14 a1.46 1.46 0 0 1 -.1 2.28 L13.99 12 l4.4 3.22 a1.47 1.47 0 0 1 .1 2.28 l-5.89 5.14 a1.48 1.48 0 0 1 -2.44 -1.1 V14.8 l-2.82 2.05 a1.5 1.5 0 0 1 -2.06 -.32 1.46 1.46 0 0 1 .32 -2.05 L9 12 5.6 9.52 a1.46 1.46 0 0 1 -.32 -2.05 1.5 1.5 0 0 1 2.06 -.32 l2.82 2.05 V2.47 c0 -.58 .34 -1.1 .86 -1.34 m2.09 17.17 2.06 -1.8 -2.06 -1.5z m0 -9.3 2.06 -1.5 -2.06 -1.8z
            path(
                fill = SolidColor(Color.Black),
            ) {
                // M 11.02 1.13
                moveTo(x = 11.02f, y = 1.13f)
                // a 1.5 1.5 0 0 1 1.58 0.23
                arcToRelative(
                    a = 1.5f,
                    b = 1.5f,
                    theta = 0.0f,
                    isMoreThanHalf = false,
                    isPositiveArc = true,
                    dx1 = 1.58f,
                    dy1 = 0.23f,
                )
                // l 5.9 5.14
                lineToRelative(dx = 5.9f, dy = 5.14f)
                // a 1.46 1.46 0 0 1 -0.1 2.28
                arcToRelative(
                    a = 1.46f,
                    b = 1.46f,
                    theta = 0.0f,
                    isMoreThanHalf = false,
                    isPositiveArc = true,
                    dx1 = -0.1f,
                    dy1 = 2.28f,
                )
                // L 13.99 12
                lineTo(x = 13.99f, y = 12.0f)
                // l 4.4 3.22
                lineToRelative(dx = 4.4f, dy = 3.22f)
                // a 1.47 1.47 0 0 1 0.1 2.28
                arcToRelative(
                    a = 1.47f,
                    b = 1.47f,
                    theta = 0.0f,
                    isMoreThanHalf = false,
                    isPositiveArc = true,
                    dx1 = 0.1f,
                    dy1 = 2.28f,
                )
                // l -5.89 5.14
                lineToRelative(dx = -5.89f, dy = 5.14f)
                // a 1.48 1.48 0 0 1 -2.44 -1.1
                arcToRelative(
                    a = 1.48f,
                    b = 1.48f,
                    theta = 0.0f,
                    isMoreThanHalf = false,
                    isPositiveArc = true,
                    dx1 = -2.44f,
                    dy1 = -1.1f,
                )
                // V 14.8
                verticalLineTo(y = 14.8f)
                // l -2.82 2.05
                lineToRelative(dx = -2.82f, dy = 2.05f)
                // a 1.5 1.5 0 0 1 -2.06 -0.32
                arcToRelative(
                    a = 1.5f,
                    b = 1.5f,
                    theta = 0.0f,
                    isMoreThanHalf = false,
                    isPositiveArc = true,
                    dx1 = -2.06f,
                    dy1 = -0.32f,
                )
                // a 1.46 1.46 0 0 1 0.32 -2.05
                arcToRelative(
                    a = 1.46f,
                    b = 1.46f,
                    theta = 0.0f,
                    isMoreThanHalf = false,
                    isPositiveArc = true,
                    dx1 = 0.32f,
                    dy1 = -2.05f,
                )
                // L 9 12
                lineTo(x = 9.0f, y = 12.0f)
                // L 5.6 9.52
                lineTo(x = 5.6f, y = 9.52f)
                // a 1.46 1.46 0 0 1 -0.32 -2.05
                arcToRelative(
                    a = 1.46f,
                    b = 1.46f,
                    theta = 0.0f,
                    isMoreThanHalf = false,
                    isPositiveArc = true,
                    dx1 = -0.32f,
                    dy1 = -2.05f,
                )
                // a 1.5 1.5 0 0 1 2.06 -0.32
                arcToRelative(
                    a = 1.5f,
                    b = 1.5f,
                    theta = 0.0f,
                    isMoreThanHalf = false,
                    isPositiveArc = true,
                    dx1 = 2.06f,
                    dy1 = -0.32f,
                )
                // l 2.82 2.05
                lineToRelative(dx = 2.82f, dy = 2.05f)
                // V 2.47
                verticalLineTo(y = 2.47f)
                // c 0 -0.58 0.34 -1.1 0.86 -1.34
                curveToRelative(
                    dx1 = 0.0f,
                    dy1 = -0.58f,
                    dx2 = 0.34f,
                    dy2 = -1.1f,
                    dx3 = 0.86f,
                    dy3 = -1.34f,
                )
                // m 2.09 17.17
                moveToRelative(dx = 2.09f, dy = 17.17f)
                // l 2.06 -1.8
                lineToRelative(dx = 2.06f, dy = -1.8f)
                // l -2.06 -1.5z
                lineToRelative(dx = -2.06f, dy = -1.5f)
                close()
                // m 0 -9.3
                moveToRelative(dx = 0.0f, dy = -9.3f)
                // l 2.06 -1.5
                lineToRelative(dx = 2.06f, dy = -1.5f)
                // l -2.06 -1.8z
                lineToRelative(dx = -2.06f, dy = -1.8f)
                close()
            }
        }.build().also { _bluetoothSolid = it }
    }

@Suppress("ObjectPropertyName")
private var _bluetoothSolid: ImageVector? = null
