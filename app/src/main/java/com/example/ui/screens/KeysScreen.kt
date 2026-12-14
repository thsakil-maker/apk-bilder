package com.example.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.engine.SigningProfile
import com.example.ui.theme.MonoFontFamily

@Composable
fun KeysScreen(
  profiles: List<SigningProfile>,
  activeProfileId: String?,
  onSelectProfile: (String) -> Unit,
  onCreateProfile: (name: String, cn: String, org: String, country: String, years: Int) -> Unit,
  onDeleteProfile: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  var showCreateDialog by remember { mutableStateOf(false) }

  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    LazyColumn(
      modifier = Modifier.widthIn(max = 680.dp).fillMaxSize(),
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
              text = stringResource(R.string.keys_title),
              style = MaterialTheme.typography.headlineMedium,
            )
            Text(
              text = stringResource(R.string.keys_subtitle),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Button(
            onClick = { showCreateDialog = true },
            modifier = Modifier.minimumInteractiveComponentSize().testTag("new_key_button"),
            shape = RoundedCornerShape(12.dp),
          ) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("New Key")
          }
        }
      }

      items(profiles, key = { it.id }) { profile ->
        val isActive = profile.id == activeProfileId
        Surface(
          shape = RoundedCornerShape(20.dp),
          color =
            if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
            else MaterialTheme.colorScheme.surfaceContainer,
          modifier =
            Modifier.fillMaxWidth()
              .clip(RoundedCornerShape(20.dp))
              .then(
                if (isActive) {
                  Modifier.border(
                    width = 1.5.dp,
                    color = MaterialTheme.colorScheme.primary,
                    shape = RoundedCornerShape(20.dp),
                  )
                } else Modifier
              )
              .clickable { onSelectProfile(profile.id) },
        ) {
          Column(modifier = Modifier.padding(18.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
              ) {
                Icon(
                  imageVector = Icons.Rounded.VerifiedUser,
                  contentDescription = null,
                  tint =
                    if (isActive) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(10.dp))
                Column {
                  Text(
                    text = profile.name,
                    style = MaterialTheme.typography.titleMedium,
                  )
                  Text(
                    text =
                      "CN=${profile.commonName}, O=${profile.organization}, C=${profile.country} • ${profile.validYears}y",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }

              Row(verticalAlignment = Alignment.CenterVertically) {
                if (isActive) {
                  Surface(
                    color = MaterialTheme.colorScheme.primary,
                    shape = RoundedCornerShape(8.dp),
                  ) {
                    Text(
                      text = stringResource(R.string.active_badge),
                      color = MaterialTheme.colorScheme.onPrimary,
                      style = MaterialTheme.typography.labelSmall,
                      fontWeight = FontWeight.Bold,
                      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                  }
                }
                if (profiles.size > 1) {
                  IconButton(
                    onClick = { onDeleteProfile(profile.id) },
                    modifier = Modifier.minimumInteractiveComponentSize(),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.DeleteOutline,
                      contentDescription = stringResource(R.string.delete_key_cd),
                      tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              }
            }

            Spacer(Modifier.height(12.dp))
            Surface(
              color = MaterialTheme.colorScheme.surfaceVariant,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Text(
                  text = "SHA-256: ${profile.sha256Fingerprint}",
                  fontFamily = MonoFontFamily,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = "SHA-1: ${profile.sha1Fingerprint}",
                  fontFamily = MonoFontFamily,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }
      }
    }
  }

  if (showCreateDialog) {
    CreateKeyDialog(
      onDismiss = { showCreateDialog = false },
      onConfirm = { name, cn, org, country, years ->
        onCreateProfile(name, cn, org, country, years)
        showCreateDialog = false
      },
    )
  }
}

@Composable
private fun CreateKeyDialog(
  onDismiss: () -> Unit,
  onConfirm: (name: String, cn: String, org: String, country: String, years: Int) -> Unit,
) {
  var name by remember { mutableStateOf("My Release Key") }
  var commonName by remember { mutableStateOf("Developer") }
  var organization by remember { mutableStateOf("Mobile Studio") }
  var country by remember { mutableStateOf("US") }
  var yearsText by remember { mutableStateOf("25") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.new_key_cta)) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("Profile Name") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = commonName,
          onValueChange = { commonName = it },
          label = { Text(stringResource(R.string.key_cn_label)) },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = organization,
          onValueChange = { organization = it },
          label = { Text(stringResource(R.string.key_org_label)) },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          OutlinedTextField(
            value = country,
            onValueChange = { country = it.take(2) },
            label = { Text(stringResource(R.string.key_country_label)) },
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
          OutlinedTextField(
            value = yearsText,
            onValueChange = { yearsText = it.filter(Char::isDigit).take(2) },
            label = { Text(stringResource(R.string.key_years_label)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onConfirm(
            name,
            commonName,
            organization,
            country,
            yearsText.toIntOrNull() ?: 25,
          )
        },
        modifier = Modifier.testTag("generate_key_confirm_button"),
      ) {
        Text(stringResource(R.string.create_key_confirm))
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text(stringResource(R.string.cancel))
      }
    },
  )
}
