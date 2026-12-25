package com.example.tagger

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

private val WARN = Color(0xFFFFB74D)
private val FIELD_COLOR = Color(0xFF8AB4F8)

/**
 * The typed text with every word that is not an existing tag painted orange.
 * @key:value searches are light blue when the key exists, orange when it does not.
 */
private fun colorUnknown(
    text: String,
    catalog: TagCatalog,
    skip: SuggestionSet?
): AnnotatedString = buildAnnotatedString {
    append(text)

    for (t in tokenize(text)) {
        var s = t.start
        if (text[s] == '-') s++
        if (s < t.end && text[s] == '@') {
            val colon = text.indexOf(':', s)
            val key = if (colon in s until t.end) text.substring(s + 1, colon) else null
            val ok = key != null && key in QUERY_FIELDS
            addStyle(SpanStyle(color = if (ok) FIELD_COLOR else WARN), s, t.end)
        }
    }

    for (p in scanParts(text)) {
        // The word being typed (still being suggested) is left alone.
        if (skip != null && p.start == skip.start && p.end == skip.end) continue
        val name = text.substring(p.start, p.end)
        if (name == UNTAGGED || name == NOTED || catalog.byName(name) != null) continue
        addStyle(SpanStyle(color = WARN), p.start, p.end)
    }
}

/** Puts the dropdown directly under the field it belongs to. */
private object BelowAnchor : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset = IntOffset(anchorBounds.left, anchorBounds.bottom)
}

/**
 * The filter field. Plain typed text, like an imageboard search.
 * While you type, a dropdown suggests tags for the word under the cursor.
 * Picking one replaces that word and moves on, ready for the next tag.
 * Words that are not existing tags are painted orange inside the field.
 * [errors] = syntax problems in the typed text (shown under the field).
 * [counts] = files per tag id in the current folder (shown in the dropdown).
 * The field is COMPACT_FIELD_HEIGHT tall (same as the subfolder switch and the tag search).
 */
@Composable
fun FilterBar(
    text: String,
    errors: List<String>,
    catalog: TagCatalog,
    counts: Map<Int, Int>?,
    onChange: (String) -> Unit
) {
    val focus = LocalFocusManager.current
    val density = LocalDensity.current

    // The field keeps its own cursor position. The text itself belongs to the caller.
    var field by remember { mutableStateOf(TextFieldValue(text)) }
    if (field.text != text) field = TextFieldValue(text, TextRange(text.length))

    var focused by remember { mutableStateOf(false) }
    var boxWidthPx by remember { mutableIntStateOf(0) }

    fun change(v: TextFieldValue) {
        val lowered = v.copy(text = v.text.lowercase())
        field = lowered
        onChange(lowered.text)
    }

    val suggestions = remember(field.text, field.selection, catalog, counts) {
        if (field.selection.collapsed) {
            suggestFor(field.text, field.selection.start, catalog, counts, 6)
        } else null
    }

    val transformation = remember(catalog, suggestions) {
        VisualTransformation { t ->
            TransformedText(
                colorUnknown(t.text, catalog, suggestions),
                OffsetMapping.Identity
            )
        }
    }

    fun pick(name: String) {
        val s = suggestions ?: return
        val (newText, cursor) = applySuggestion(field.text, s, name)
        field = TextFieldValue(newText, TextRange(cursor))
        onChange(newText)
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(COMPACT_FIELD_HEIGHT)
                .onSizeChanged { boxWidthPx = it.width }
        ) {
            Row(
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF2A2A2A)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicTextField(
                    value = field,
                    onValueChange = { change(it) },
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 13.sp, color = Color.White),
                    cursorBrush = SolidColor(Color.White),
                    visualTransformation = transformation,
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        capitalization = KeyboardCapitalization.None,
                        keyboardType = KeyboardType.Text,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .onFocusChanged { focused = it.isFocused },
                    decorationBox = { inner ->
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (field.text.isEmpty()) {
                                Text(
                                    "filter: friend tree -family  a|b  @name:img",
                                    fontSize = 13.sp,
                                    color = Color.Gray,
                                    maxLines = 1
                                )
                            }
                            inner()
                        }
                    }
                )

                if (field.text.isNotEmpty()) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .clickable { onChange("") }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("\u2715", fontSize = 13.sp, color = Color(0xFFBDBDBD))
                    }
                }
            }

            if (focused && suggestions != null) {
                // focusable = false: the keyboard and the cursor stay in the field.
                Popup(
                    popupPositionProvider = BelowAnchor,
                    properties = PopupProperties(focusable = false)
                ) {
                    Column(
                        Modifier
                            .width(with(density) { boxWidthPx.toDp() })
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF383838))
                    ) {
                        suggestions.items.forEach { s ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { pick(s.name) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    s.name,
                                    fontSize = 13.sp,
                                    color = Color.White,
                                    modifier = Modifier.weight(1f)
                                )
                                if (s.count != null) {
                                    Text(
                                        "${s.count}",
                                        fontSize = 12.sp,
                                        color = Color(0xFF9AA0A6)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (errors.isNotEmpty()) {
            Text(
                errors.first(),
                color = WARN, fontSize = 12.sp,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp)
            )
        }
    }
}