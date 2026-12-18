package com.example.feature.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.components.UserAvatar
import com.example.core.designsystem.components.bundledAvatarIds
import com.example.domain.model.User

@Composable
internal fun AvatarPicker(
    user: User,
    saving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (String?) -> Unit
) {
    val ids = bundledAvatarIds()
    var selected by rememberSaveable(user.id) { mutableStateOf(user.avatarId?.takeIf { it in ids }) }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("Choose a profile picture") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                UserAvatar(user.name, 64.dp, Modifier.align(Alignment.CenterHorizontally), selected)
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(66.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp).selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(listOf(null) + ids, key = { it ?: "initials" }) { id ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = if (selected == id) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surface,
                            modifier = Modifier.selectable(selected == id, !saving, Role.RadioButton) { selected = id }
                        ) {
                            Box(Modifier.padding(5.dp), contentAlignment = Alignment.Center) {
                                UserAvatar(if (id == null) user.name else "Picture ${id.substringAfterLast('-')}",
                                    size = 50.dp, avatarId = id)
                            }
                        }
                    }
                }
                if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(selected) }, enabled = !saving) {
            Text(if (saving) "Saving…" else "Save")
        } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text("Cancel") } }
    )
}
