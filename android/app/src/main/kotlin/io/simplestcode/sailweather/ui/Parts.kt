package io.simplestcode.sailweather.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Decorative, colored like the text around it. The text next to it, or the button, has the words. */
@Composable
fun SailIcon(@DrawableRes id: Int, modifier: Modifier = Modifier, size: Dp = 20.dp, tint: Color = LocalContentColor.current) {
    Icon(painterResource(id), contentDescription = null, modifier = modifier.size(size), tint = tint)
}

/** One line that shrinks to fit the width, instead of being cut. */
@Composable
fun FitText(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = LocalContentColor.current, minimumScale: Float = 0.6f) =
    FitText(AnnotatedString(text), style, modifier, color, minimumScale)

@Composable
fun FitText(text: AnnotatedString, style: TextStyle, modifier: Modifier = Modifier, color: Color = LocalContentColor.current, minimumScale: Float = 0.6f) {
    BasicText(
        text, modifier, style, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, color = { color },
        autoSize = TextAutoSize.StepBased(minFontSize = style.fontSize * minimumScale, maxFontSize = style.fontSize, stepSize = 0.5.sp),
    )
}
