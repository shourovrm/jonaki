package app.jonaki.feature.chat

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.jonaki.core.ui.MarkdownBlock

private val AnswerImageShape = RoundedCornerShape(12.dp)

/** About a quarter of the screen, so that the text around the picture stays in view; a tap opens it full size. */
private val AnswerImageHeight = 220.dp

/**
 * A picture the model placed in its answer with `![description](path)`: an
 * SVG drawn by the locked-down [SvgView], any other file decoded at the
 * width of the chat. The description is the caption; a tap opens the
 * picture full size.
 */
@Composable
internal fun AnswerImage(block: MarkdownBlock.Image) {
    var isOpen by remember(block.path) { mutableStateOf(false) }
    val isSvg = block.path.endsWith(".svg", ignoreCase = true)
    Column(Modifier.fillMaxWidth()) {
        if (isSvg) {
            SvgView(
                path = block.path,
                allowsZoom = false,
                modifier = Modifier.fillMaxWidth().height(AnswerImageHeight).clip(AnswerImageShape),
                onClick = { isOpen = true },
            )
        } else {
            RasterAnswerImage(block.path, onClick = { isOpen = true })
        }
        if (block.description.isNotEmpty()) {
            Text(
                block.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
    if (isOpen && isSvg) {
        FullSvgDialog(block.path, onDismiss = { isOpen = false })
    }
    if (isOpen && !isSvg) {
        FullImageDialog(block.path, onDismiss = { isOpen = false })
    }
}

@Composable
private fun RasterAnswerImage(path: String, onClick: () -> Unit) {
    val images = LocalChatImages.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val widthPx = constraints.maxWidth
        val result by produceState<ChatImageResult?>(null, path, widthPx) {
            // Decoded for the chat's width, so a large photo costs about what the screen shows.
            value = images?.full(path, widthPx, widthPx * 2) ?: ChatImageResult.Missing
        }
        when (val shown = result) {
            is ChatImageResult.Loaded -> Image(
                bitmap = shown.image,
                contentDescription = stringResource(R.string.chat_image_open),
                contentScale = ContentScale.Fit,
                alignment = Alignment.TopStart,
                modifier = Modifier
                    .heightIn(max = AnswerImageHeight)
                    .clip(AnswerImageShape)
                    .clickable(onClick = onClick),
            )
            ChatImageResult.Missing -> Text(
                stringResource(R.string.chat_image_missing),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant, AnswerImageShape)
                    .padding(12.dp),
            )
            null -> Box(
                Modifier
                    .fillMaxWidth()
                    .height(AnswerImageHeight)
                    .background(MaterialTheme.colorScheme.surfaceVariant, AnswerImageShape),
            )
        }
    }
}
