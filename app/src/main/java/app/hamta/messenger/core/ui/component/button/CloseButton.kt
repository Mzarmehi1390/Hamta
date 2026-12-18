package app.hamta.messenger.core.ui.component.button

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.hamta.messenger.R
import app.hamta.messenger.ui.theme.ClayIconButton
import app.hamta.messenger.ui.theme.FaIcon
import app.hamta.messenger.ui.theme.FaIcons
import app.hamta.messenger.ui.theme.HamtaShapes

@Composable
fun CloseButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier.Companion
) {
    ClayIconButton(
        onClick = onClick,
        modifier = modifier,
        size = 36.dp,
        shape = RoundedCornerShape(HamtaShapes.IconButtonRadius),
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        FaIcon(
            glyph = FaIcons.Close,
            contentDescription = stringResource(R.string.cd_close),
            size = 15.dp
        )
    }
}
