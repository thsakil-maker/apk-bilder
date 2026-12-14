package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.engine.ArchiveInspection
import com.example.engine.ArchiveKind
import com.example.engine.BuildOptions
import com.example.engine.BuildResult
import com.example.engine.SigningProfile
import com.example.ui.components.ArchiveKindBadge
import com.example.ui.components.HeroDropZoneCard
import com.example.ui.components.SigningPipelineProgressCard
import com.example.ui.components.formatBytes
import com.example.ui.theme.MonoFontFamily
import com.example.viewmodel.BuildUiState
import com.example.viewmodel.InspectionUiState

@Composable
fun BuildScreen(
  uiState: BuildUiState,
  onPickArchive: () -> Unit,
  onSelectInnerApk: (String) -> Unit,
  onUpdateOptions: ((BuildOptions) -> BuildOptions) -> Unit,
  onSelectSigningProfile: (String) -> Unit,
  onBuildClick: () -> Unit,
  onSaveResult: (BuildResult) -> Unit,
  onShareResult: (BuildResult) -> Unit,
  modifier: Modifier = Modifier,
) {
  val readyInspection = (uiState.inspectionState as? InspectionUiState.Ready)?.inspection

  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    LazyColumn(
      modifier = Modifier.widthIn(max = 680.dp).fillMaxSize(),
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      item {
        HeroDropZoneCard(
          hasSelection = readyInspection != null,
          selectedFileName = readyInspection?.sourceName,
          onPickFileClick = onPickArchive,
        )
      }

      when (val state = uiState.inspectionState) {
        InspectionUiState.Empty -> {
          item { EmptyCapabilitiesCard() }
        }
        is InspectionUiState.Loading -> {
          item {
            Surface(
              shape = RoundedCornerShape(20.dp),
              color = MaterialTheme.colorScheme.surfaceContainer,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier.padding(20.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                CircularProgressIndicator(modifier = Modifier.size(26.dp), strokeWidth = 2.5.dp)
                Spacer(Modifier.width(14.dp))
                Column {
                  Text(
                    text = "Inspecting ${state.fileName}…",
                    style = MaterialTheme.typography.titleMedium,
                  )
                  Text(
                    text = "Scanning entries, DEX files, native ABIs, and manifest",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          }
        }
        is InspectionUiState.Error -> {
          item {
            Surface(
              shape = RoundedCornerShape(20.dp),
              color = MaterialTheme.colorScheme.errorContainer,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier.padding(18.dp),
                verticalAlignment = Alignment.Top,
              ) {
                Icon(
                  imageVector = Icons.Rounded.ErrorOutline,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onErrorContainer,
                )
                Spacer(Modifier.width(12.dp))
                Column {
                  Text(
                    text = "Archive Error",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                  )
                  Spacer(Modifier.height(4.dp))
                  Text(
                    text = state.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                  )
                }
              }
            }
          }
        }
        is InspectionUiState.Ready -> {
          val inspection = state.inspection
          item { ArchiveSummaryCard(inspection = inspection) }

          if (
            inspection.kind == ArchiveKind.ZIP_CONTAINING_APK &&
              inspection.innerApkEntries.size > 1
          ) {
            item {
              InnerApkSelectorCard(
                inspection = inspection,
                onSelectInnerApk = onSelectInnerApk,
              )
            }
          }

          if (
            inspection.kind == ArchiveKind.READY_APK ||
              inspection.kind == ArchiveKind.ZIP_CONTAINING_APK
          ) {
            item {
              SigningAndAlignCard(
                options = uiState.options,
                profiles = uiState.signingProfiles,
                activeProfileId = uiState.activeProfileId,
                onUpdateOptions = onUpdateOptions,
                onSelectProfile = onSelectSigningProfile,
              )
            }

            item {
              Button(
                onClick = onBuildClick,
                enabled = !uiState.isBuilding,
                modifier =
                  Modifier.fillMaxWidth()
                    .height(54.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("build_apk_button"),
                shape = RoundedCornerShape(16.dp),
              ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                  text =
                    if (uiState.isBuilding) stringResource(R.string.building_in_progress)
                    else stringResource(R.string.build_apk_cta),
                  style = MaterialTheme.typography.labelLarge,
                )
              }
            }
          } else if (inspection.kind == ArchiveKind.GRADLE_SOURCE) {
            item {
              GradleSourceActionCard(
                inspection = inspection,
                isBuilding = uiState.isBuilding,
                onPrepareClick = onBuildClick,
              )
            }
          } else {
            item {
              Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier.padding(18.dp),
                  verticalAlignment = Alignment.Top,
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                  )
                  Spacer(Modifier.width(12.dp))
                  Text(
                    text =
                      "This archive has no compiled AndroidManifest.xml / classes.dex, no inner .apk files, and no Gradle build script. Inspect its contents below to check what is inside.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          }

          item {
            AnimatedVisibility(
              visible = uiState.isBuilding,
              enter = fadeIn() + expandVertically(),
            ) {
              SigningPipelineProgressCard(
                stage = uiState.buildStage,
                progress = uiState.buildProgress,
              )
            }
          }

          if (uiState.buildError != null) {
            item {
              Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text(
                  text = uiState.buildError,
                  color = MaterialTheme.colorScheme.onErrorContainer,
                  style = MaterialTheme.typography.bodyMedium,
                  modifier = Modifier.padding(16.dp),
                )
              }
            }
          }

          if (uiState.buildResult != null) {
            item {
              BuildResultCard(
                result = uiState.buildResult,
                onSaveClick = { onSaveResult(uiState.buildResult) },
                onShareClick = { onShareResult(uiState.buildResult) },
              )
            }
          }

          item { EntriesPreviewCard(inspection = inspection) }
        }
      }
    }
  }
}

@Composable
private fun EmptyCapabilitiesCard() {
  Surface(
    shape = RoundedCornerShape(20.dp),
    color = MaterialTheme.colorScheme.surfaceContainer,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier.padding(18.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
        text = "How Zip2Apk Works",
        style = MaterialTheme.typography.titleMedium,
      )
      CapabilityRow(
        icon = Icons.Rounded.Android,
        title = "APK, APKS, XAPK & APK-in-ZIP",
        subtitle =
          "Extracts the APK, zipaligns resources.arsc (4B) and native .so libs (16 KB), and signs with APK Signature Scheme v1 + v2 on-device.",
      )
      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
      CapabilityRow(
        icon = Icons.Rounded.Code,
        title = "AI Studio / Gradle Source ZIP",
        subtitle =
          "Reads your project metadata and embeds an automated GitHub Actions APK workflow so you can build an installable APK with zero PC setup.",
      )
    }
  }
}

@Composable
private fun CapabilityRow(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  title: String,
  subtitle: String,
) {
  Row(verticalAlignment = Alignment.Top) {
    Box(
      modifier =
        Modifier.size(36.dp)
          .clip(RoundedCornerShape(10.dp))
          .background(MaterialTheme.colorScheme.surfaceVariant),
      contentAlignment = Alignment.Center,
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(20.dp),
      )
    }
    Spacer(Modifier.width(12.dp))
    Column {
      Text(text = title, style = MaterialTheme.typography.labelLarge)
      Spacer(Modifier.height(2.dp))
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArchiveSummaryCard(inspection: ArchiveInspection) {
  Surface(
    shape = RoundedCornerShape(20.dp),
    color = MaterialTheme.colorScheme.surfaceContainer,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(18.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = stringResource(R.string.archive_summary_title),
          style = MaterialTheme.typography.titleMedium,
        )
        ArchiveKindBadge(kind = inspection.kind)
      }

      Spacer(Modifier.height(14.dp))
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        StatChip("Size", formatBytes(inspection.sourceSizeBytes))
        StatChip("Entries", inspection.entryCount.toString())
        if (inspection.dexCount > 0) {
          StatChip("DEX", inspection.dexCount.toString())
        }
        if (inspection.hasResourcesArsc) {
          StatChip("Resources", "arsc")
        }
        if (inspection.nativeAbis.isNotEmpty()) {
          StatChip("ABIs", inspection.nativeAbis.joinToString(", "))
        }
        if (inspection.existingSignatures.isNotEmpty()) {
          StatChip("Existing Sig", "${inspection.existingSignatures.size} files")
        }
      }
    }
  }
}

@Composable
private fun StatChip(label: String, value: String) {
  Surface(
    color = MaterialTheme.colorScheme.surfaceVariant,
    shape = RoundedCornerShape(10.dp),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "$label: ",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Text(
        text = value,
        fontFamily = MonoFontFamily,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
      )
    }
  }
}

@Composable
private fun InnerApkSelectorCard(
  inspection: ArchiveInspection,
  onSelectInnerApk: (String) -> Unit,
) {
  Surface(
    shape = RoundedCornerShape(20.dp),
    color = MaterialTheme.colorScheme.surfaceContainer,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(18.dp)) {
      Text(
        text = "Select Inner APK (${inspection.innerApkEntries.size} found)",
        style = MaterialTheme.typography.titleMedium,
      )
      Spacer(Modifier.height(8.dp))
      inspection.innerApkEntries.forEach { apk ->
        val selected = apk.path == inspection.selectedInnerApk
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .clip(RoundedCornerShape(12.dp))
              .clickable { onSelectInnerApk(apk.path) }
              .padding(vertical = 8.dp, horizontal = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          RadioButton(selected = selected, onClick = { onSelectInnerApk(apk.path) })
          Spacer(Modifier.width(6.dp))
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = apk.path,
              fontFamily = MonoFontFamily,
              style = MaterialTheme.typography.labelMedium,
            )
            Text(
              text = formatBytes(apk.uncompressedSize),
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun SigningAndAlignCard(
  options: BuildOptions,
  profiles: List<SigningProfile>,
  activeProfileId: String?,
  onUpdateOptions: ((BuildOptions) -> BuildOptions) -> Unit,
  onSelectProfile: (String) -> Unit,
) {
  val activeProfile = profiles.firstOrNull { it.id == activeProfileId } ?: profiles.firstOrNull()
  var menuExpanded by remember { mutableStateOf(false) }

  Surface(
    shape = RoundedCornerShape(20.dp),
    color = MaterialTheme.colorScheme.surfaceContainer,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(18.dp)) {
      Text(
        text = stringResource(R.string.build_options_title),
        style = MaterialTheme.typography.titleMedium,
      )
      Spacer(Modifier.height(10.dp))

      OptionSwitchRow(
        label = stringResource(R.string.opt_align_resources),
        checked = options.alignResources,
        onCheckedChange = { v -> onUpdateOptions { it.copy(alignResources = v) } },
      )
      OptionSwitchRow(
        label = stringResource(R.string.opt_align_so_16k),
        checked = options.alignSo16Kb,
        onCheckedChange = { v -> onUpdateOptions { it.copy(alignSo16Kb = v) } },
      )
      OptionSwitchRow(
        label = stringResource(R.string.opt_strip_old_sigs),
        checked = options.stripOldSignatures,
        onCheckedChange = { v -> onUpdateOptions { it.copy(stripOldSignatures = v) } },
      )
      OptionSwitchRow(
        label = stringResource(R.string.opt_sign_v1_v2),
        checked = options.signV1AndV2,
        onCheckedChange = { v -> onUpdateOptions { it.copy(signV1AndV2 = v) } },
      )

      if (options.signV1AndV2 && activeProfile != null) {
        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.height(12.dp))
        Text(
          text = stringResource(R.string.active_key_label),
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Box {
          Row(
            modifier =
              Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable { menuExpanded = true }
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .testTag("signing_key_selector"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
              Icon(
                imageVector = Icons.Rounded.Key,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
              )
              Spacer(Modifier.width(10.dp))
              Column {
                Text(
                  text = activeProfile.name,
                  style = MaterialTheme.typography.labelLarge,
                )
                Text(
                  text = "SHA-256: ${activeProfile.sha256Fingerprint.take(23)}…",
                  fontFamily = MonoFontFamily,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            Icon(Icons.Rounded.ExpandMore, contentDescription = "Choose signing key")
          }

          DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
          ) {
            profiles.forEach { profile ->
              DropdownMenuItem(
                text = {
                  Column {
                    Text(profile.name, style = MaterialTheme.typography.labelLarge)
                    Text(
                      profile.commonName,
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                },
                onClick = {
                  onSelectProfile(profile.id)
                  menuExpanded = false
                },
              )
            }
          }
        }
      } else if (!options.signV1AndV2) {
        Spacer(Modifier.height(8.dp))
        Text(
          text = "Warning: Unsigned APKs cannot be installed directly on Android without signing.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.error,
        )
      }
    }
  }
}

@Composable
private fun OptionSwitchRow(
  label: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
) {
  Row(
    modifier =
      Modifier.fillMaxWidth()
        .clip(RoundedCornerShape(10.dp))
        .clickable { onCheckedChange(!checked) }
        .padding(vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.bodyMedium,
      modifier = Modifier.weight(1f).padding(end = 12.dp),
    )
    Switch(checked = checked, onCheckedChange = onCheckedChange)
  }
}

@Composable
private fun GradleSourceActionCard(
  inspection: ArchiveInspection,
  isBuilding: Boolean,
  onPrepareClick: () -> Unit,
) {
  val info = inspection.gradleInfo
  Surface(
    shape = RoundedCornerShape(20.dp),
    color = MaterialTheme.colorScheme.surfaceContainer,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(18.dp)) {
      Text(
        text = "Android Gradle Project Detected",
        style = MaterialTheme.typography.titleMedium,
      )
      Spacer(Modifier.height(6.dp))
      Text(
        text =
          "This ZIP contains Kotlin/Gradle source code rather than compiled DEX bytecode. Android phones cannot compile Kotlin + Jetpack Compose locally, so Zip2Apk can embed a zero-config GitHub Actions APK builder into your ZIP to produce a directly installable APK in the cloud.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      if (info != null) {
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
            info.appName?.let { KeyValLine("App Name", it) }
            info.applicationId?.let { KeyValLine("Package ID", it) }
            if (info.minSdk != null || info.targetSdk != null) {
              KeyValLine("SDK", "min ${info.minSdk ?: "?"} / target ${info.targetSdk ?: "?"}")
            }
            KeyValLine("Source Files", "${info.kotlinFileCount} Kotlin/Java files")
            KeyValLine("Jetpack Compose", if (info.hasCompose) "Yes" else "No")
          }
        }
      }

      Spacer(Modifier.height(16.dp))
      Button(
        onClick = onPrepareClick,
        enabled = !isBuilding,
        modifier =
          Modifier.fillMaxWidth()
            .height(52.dp)
            .minimumInteractiveComponentSize()
            .testTag("prepare_gradle_zip_button"),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
      ) {
        Icon(Icons.Rounded.Code, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(
          text = stringResource(R.string.prepare_gradle_zip_cta),
          style = MaterialTheme.typography.labelLarge,
        )
      }
    }
  }
}

@Composable
private fun KeyValLine(label: String, value: String) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
      text = value,
      fontFamily = MonoFontFamily,
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurface,
    )
  }
}

@Composable
private fun BuildResultCard(
  result: BuildResult,
  onSaveClick: () -> Unit,
  onShareClick: () -> Unit,
) {
  val isApk = result.kind != ArchiveKind.GRADLE_SOURCE
  Surface(
    shape = RoundedCornerShape(22.dp),
    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
    modifier =
      Modifier.fillMaxWidth()
        .border(
          width = 1.dp,
          color = MaterialTheme.colorScheme.primary,
          shape = RoundedCornerShape(22.dp),
        ),
  ) {
    Column(modifier = Modifier.padding(18.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector =
            if (isApk) Icons.Rounded.VerifiedUser else Icons.Rounded.CheckCircle,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(26.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column {
          Text(
            text =
              if (isApk) stringResource(R.string.result_ready_title)
              else stringResource(R.string.result_gradle_ready_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = "${result.outputFileName} • ${formatBytes(result.outputSizeBytes)}",
            fontFamily = MonoFontFamily,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
          )
        }
      }

      Spacer(Modifier.height(12.dp))
      if (isApk) {
        Text(
          text =
            "Signed (${if (result.v1Signed) "v1" else ""}${if (result.v2Signed) "+v2" else ""}) with ${result.signingProfileName} • ${result.alignedEntriesCount} aligned entries",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(4.dp))
        Text(
          text = "Cert SHA-256: ${result.sha256Fingerprint}",
          fontFamily = MonoFontFamily,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Text(
          text = "Tap Save APK to store it in Downloads, then open it in your Files app to install.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      } else {
        Text(
          text = result.sha256Fingerprint,
          fontFamily = MonoFontFamily,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Text(
          text = "Save this ZIP and push its contents to GitHub — Actions will compile and upload an installable APK.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      Spacer(Modifier.height(16.dp))
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Button(
          onClick = onSaveClick,
          modifier =
            Modifier.weight(1f)
              .height(48.dp)
              .minimumInteractiveComponentSize()
              .testTag("save_output_button"),
          shape = RoundedCornerShape(12.dp),
        ) {
          Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text(
            text =
              if (isApk) stringResource(R.string.save_apk_cta)
              else stringResource(R.string.save_zip_cta)
          )
        }
        OutlinedButton(
          onClick = onShareClick,
          modifier =
            Modifier.weight(1f)
              .height(48.dp)
              .minimumInteractiveComponentSize()
              .testTag("share_output_button"),
          shape = RoundedCornerShape(12.dp),
        ) {
          Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text(text = stringResource(R.string.share_cta))
        }
      }
    }
  }
}

@Composable
private fun EntriesPreviewCard(inspection: ArchiveInspection) {
  var expanded by remember { mutableStateOf(false) }

  Surface(
    shape = RoundedCornerShape(20.dp),
    color = MaterialTheme.colorScheme.surfaceContainer,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(18.dp)) {
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .clickable { expanded = !expanded }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "${stringResource(R.string.entries_preview_title)} (${inspection.entryCount})",
          style = MaterialTheme.typography.titleMedium,
        )
        Icon(
          imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
          contentDescription = if (expanded) "Collapse entries" else "Expand entries",
        )
      }

      AnimatedVisibility(visible = expanded) {
        Column(
          modifier = Modifier.padding(top = 10.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          inspection.sampleEntries.forEach { entry ->
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = entry.path,
                fontFamily = MonoFontFamily,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                maxLines = 1,
              )
              Text(
                text = formatBytes(entry.sizeBytes),
                fontFamily = MonoFontFamily,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          if (inspection.entryCount > inspection.sampleEntries.size) {
            Text(
              text =
                "… and ${inspection.entryCount - inspection.sampleEntries.size} more entries",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
            )
          }
        }
      }
    }
  }
}
