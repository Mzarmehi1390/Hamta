package app.hamta.messenger.core.ui.component.sheet

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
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
import app.hamta.messenger.ui.theme.GlassModalEffect
import app.hamta.messenger.ui.theme.HamtaShapes
import app.hamta.messenger.ui.theme.glassSurface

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
        // Blur the page behind the sheet so background text cannot be read
        // through the translucent glass.
        GlassModalEffect()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassSurface(shape = sheetShape, alpha = 0.90f),
            content = content
        )
    }
}