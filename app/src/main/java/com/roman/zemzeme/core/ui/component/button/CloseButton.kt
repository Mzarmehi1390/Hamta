package com.roman.zemzeme.core.ui.component.button

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.roman.zemzeme.R
import com.roman.zemzeme.ui.theme.ClayIconButton

@Composable
fun CloseButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier.Companion
) {
    ClayIconButton(
        onClick = onClick,
        modifier = modifier,
        size = 36.dp,
        shape = CircleShape,
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    ) {
        Icon(
            imageVector = Icons.Default.Close,
            contentDescription = stringResource(R.string.cd_close),
            modifier = Modifier.size(18.dp)
        )
    }
}
