package com.roman.zemzeme.core.ui.component.button

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.roman.zemzeme.R
import com.roman.zemzeme.ui.theme.ClayIconButton
import com.roman.zemzeme.ui.theme.FaIcon
import com.roman.zemzeme.ui.theme.FaIcons
import com.roman.zemzeme.ui.theme.ZemzemeShapes

@Composable
fun CloseButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier.Companion
) {
    ClayIconButton(
        onClick = onClick,
        modifier = modifier,
        size = 36.dp,
        shape = RoundedCornerShape(ZemzemeShapes.IconButtonRadius),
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
