package io.simplestcode.sailweather.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.simplestcode.sailweather.AppModel
import io.simplestcode.sailweather.R
import io.simplestcode.sailweather.core.Place

/**
 * Finds a place by name in the map that comes with the app, while typing. Nothing typed leaves the device or is saved.
 * The whole window on a phone, a sheet in the middle of a larger one, like the details.
 */
@Composable
fun SearchOverlay(isVisible: Boolean, model: AppModel, close: () -> Unit, choose: (Place) -> Unit) {
    AnimatedVisibility(isVisible, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)).clickable(remember { MutableInteractionSource() }, null, onClick = close).clearAndSetSemantics {})
    }
    AnimatedVisibility(isVisible, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
        BackHandler(onBack = close)
        BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) {
            val isSheet = maxWidth >= 700.dp && maxHeight >= 500.dp
            val frame = if (isSheet) {
                Modifier.windowInsetsPadding(WindowInsets.ime).padding(vertical = 40.dp).width(620.dp).shadow(16.dp, RoundedCornerShape(28.dp))
            } else Modifier
            Box(frame.fillMaxSize().background(LocalPalette.current.panel).pointerInput(Unit) { detectTapGestures {} }) {
                // The insets include the keyboard, so the last result can always be reached.
                Search(model, close, choose, if (isSheet) Modifier else Modifier.windowInsetsPadding(WindowInsets.safeDrawing))
            }
        }
    }
}

@Composable
private fun Search(model: AppModel, close: () -> Unit, choose: (Place) -> Unit, modifier: Modifier) {
    val palette = LocalPalette.current
    val texts = LocalTexts.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    var text by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<Place>()) }
    /** The text the results are for. */
    var searched by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(text) {
        results = model.findPlaces(text)
        searched = text.trim()
    }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 14.dp, bottom = 14.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).heightIn(min = 52.dp).background(palette.tile, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
                Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
            ) {
                SailIcon(R.drawable.ic_magnifying_glass_bold, size = 22.dp, tint = palette.label)
                val style = Archivo.label.copy(color = palette.text, fontSize = 20.sp, lineHeight = 26.sp)
                val prompt = texts[R.string.search_prompt]
                BasicTextField(
                    text, { text = it }, Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = prompt }.testTag("search-text"),
                    textStyle = style, singleLine = true, cursorBrush = SolidColor(palette.action),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions { keyboard?.hide() },
                ) { field ->
                    Box {
                        if (text.isEmpty()) Text(prompt, Modifier.clearAndSetSemantics {}, style = style, color = palette.label, maxLines = 1)
                        field()
                    }
                }
            }
            val label = texts[R.string.action_close]
            Box(
                Modifier.size(52.dp).clickable(role = Role.Button, onClick = close).semantics { contentDescription = label }.testTag("close-search"),
                Alignment.Center,
            ) { SailIcon(R.drawable.ic_x_bold, size = 22.dp, tint = palette.action) }
        }
        LazyColumn(Modifier.weight(1f).testTag("search-results")) {
            items(results, key = Place::id) { place ->
                Column(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { keyboard?.hide(); choose(place) }.testTag("search-result")
                        .heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                    Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                ) {
                    val name = place.name(texts.language)
                    Text(if (name == place.localName) name else "$name (${place.localName})", fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
                    val boat = model.position?.coordinate
                    Text(
                        if (boat == null) place.coordinate.text else texts[R.string.chosen_distance, texts.miles(boat.distanceTo(place.coordinate))],
                        style = Archivo.label, color = palette.label,
                    )
                }
                HorizontalDivider(Modifier.padding(start = 16.dp), color = palette.line.copy(alpha = 0.4f))
            }
            if (results.isEmpty() && searched.isNotEmpty()) item {
                Text(texts[R.string.search_none], Modifier.padding(16.dp).testTag("search-none"), fontSize = 17.sp, lineHeight = 24.sp)
            }
        }
    }
}
