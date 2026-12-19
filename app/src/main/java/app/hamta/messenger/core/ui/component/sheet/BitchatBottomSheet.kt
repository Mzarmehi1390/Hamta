package app.hamta.messenger.core.ui.component.sheet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.hamta.messenger.ui.theme.HamtaShapes
import app.hamta.messenger.ui.theme.glassSurface
import app.hamta.messenger.ui.theme.windowBackdropBlur

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HamtaBottomSheet(
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    onDismissRequest: () -> Unit,
    content: @Composable (ColumnScope.() -> Unit),
) {
    val sheetShape = RoundedCornerShape(
        topStart = HamtaShapes.BottomSheetRadius,
        topEnd = HamtaShapes.BottomSheetRadius
    )
    ModalBottomSheet(
        modifier = modifier.statusBarsPadding(),
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        dragHandle = null,
        shape = sheetShape,
        // The frosted glass is drawn by the content column below so the sheet
        // keeps the same glass look in day and night themes.
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        scrimColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f),
    ) {
        // Frosted glass belongs to the sheet card itself; the page behind it
        // is not blurred. A high fill opacity keeps text behind unreadable.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowBackdropBlur(48)
                .glassSurface(shape = sheetShape, alpha = 0.88f),
        ) {
            // Soft neumorphic drag handle.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(38.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f))
                )
            }
            content()
        }
    }
}