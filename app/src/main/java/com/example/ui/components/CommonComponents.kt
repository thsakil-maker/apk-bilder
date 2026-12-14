package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.engine.ArchiveKind
import com.example.engine.BuildStage
import com.example.ui.theme.MonoFontFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatBytes(bytes: Long): String {
  if (bytes < 1024) return "$bytes B"
  val kb = bytes / 1024.0
  if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
  val mb = kb / 1024.0
  if (mb < 1024) return String.format(Locale.US, "%.2f MB", mb)
  val gb = mb / 1024.0
  return String.format(Locale.US, "%.2f GB", gb)
}

fun formatTimestamp(timestampMillis: Long): String {
  val fmt = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
  return fmt.format(Date(timestampMillis))
}

@Composable
fun ArchiveKindBadge(kind: ArchiveKind, modifier: Modifier = Modifier) {
  val (label, containerColor, contentColor) =
    when (kind) {
      ArchiveKind.READY_APK ->
        Triple(
          "DIRECT APK READY",
          MaterialTheme.colorScheme.primaryContainer,
          MaterialTheme.colorScheme.onPrimaryContainer,
        )
      ArchiveKind.ZIP_CONTAINING_APK ->
        Triple(
          "APK INSIDE ARCHIVE",
          MaterialTheme.colorScheme.secondaryContainer,
          MaterialTheme.colorScheme.onSecondaryContainer,
        )
      ArchiveKind.GRADLE_SOURCE ->
        Triple(
          "GRADLE SOURCE ZIP",
          MaterialTheme.colorScheme.tertiaryContainer,
          MaterialTheme.colorScheme.onTertiaryContainer,
        )
      ArchiveKind.UNKNOWN ->
        Triple(
          "UNRECOGNIZED ZIP",
          MaterialTheme.colorScheme.errorContainer,
          MaterialTheme.colorScheme.onErrorContainer,
        )
    }

  Surface(
    modifier = modifier,
    color = containerColor,
    shape = RoundedCornerShape(8.dp),
  ) {
    Text(
      text = label,
      color = contentColor,
      style = MaterialTheme.typography.labelSmall,
      fontWeight = FontWeight.Bold,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
    )
  }
}

@Composable
fun HeroDropZoneCard(
  hasSelection: Boolean,
  selectedFileName: String?,
  onPickFileClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val primary = MaterialTheme.colorScheme.primary
  val secondary = MaterialTheme.colorScheme.secondary
  val surfaceContainer = MaterialTheme.colorScheme.surfaceContainer

  Box(
    modifier =
      modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(24.dp))
        .background(
          Brush.linearGradient(
            colors = listOf(surfaceContainer, MaterialTheme.colorScheme.surfaceVariant)
          )
        )
        .border(
          width = 1.dp,
          brush =
            Brush.linearGradient(
              colors = listOf(primary.copy(alpha = 0.45f), secondary.copy(alpha = 0.25f))
            ),
          shape = RoundedCornerShape(24.dp),
        )
  ) {
    Canvas(modifier = Modifier.matchParentSize()) {
      drawCircle(
        brush =
          Brush.radialGradient(
            colors = listOf(primary.copy(alpha = 0.16f), Color.Transparent),
            center = Offset(size.width * 0.9f, size.height * 0.15f),
            radius = size.maxDimension * 0.55f,
          ),
        radius = size.maxDimension * 0.55f,
        center = Offset(size.width * 0.9f, size.height * 0.15f),
      )
      drawCircle(
        brush =
          Brush.radialGradient(
            colors = listOf(secondary.copy(alpha = 0.10f), Color.Transparent),
            center = Offset(size.width * 0.1f, size.height * 0.9f),
            radius = size.maxDimension * 0.45f,
          ),
        radius = size.maxDimension * 0.45f,
        center = Offset(size.width * 0.1f, size.height * 0.9f),
      )
    }

    if (!hasSelection) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.Start,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Box(
            modifier =
              Modifier.size(48.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Rounded.FolderZip,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onPrimaryContainer,
              modifier = Modifier.size(28.dp),
            )
          }
          Spacer(Modifier.width(14.dp))
          Column {
            Text(
              text = stringResource(R.string.hero_title),
              style = MaterialTheme.typography.titleLarge,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text = "v1 + v2 APK Signer & ZipAlign",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.primary,
            )
          }
        }

        Spacer(Modifier.height(14.dp))
        Text(
          text = stringResource(R.string.hero_subtitle),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(20.dp))
        Button(
          onClick = onPickFileClick,
          modifier = Modifier.fillMaxWidth().height(52.dp).testTag("pick_zip_button"),
          shape = RoundedCornerShape(14.dp),
          colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
        ) {
          Icon(Icons.Rounded.UploadFile, contentDescription = null)
          Spacer(Modifier.width(8.dp))
          Text(
            text = stringResource(R.string.pick_zip_cta),
            style = MaterialTheme.typography.labelLarge,
          )
        }

        Spacer(Modifier.height(12.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          FeatureMiniPill(icon = Icons.Rounded.Archive, label = ".zip / .apks")
          FeatureMiniPill(icon = Icons.Rounded.Build, label = "ZipAlign")
          FeatureMiniPill(icon = Icons.Rounded.Security, label = "v1 + v2 Sign")
        }
      }
    } else {
      Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Box(
            modifier =
              Modifier.size(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Rounded.FolderZip,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
          }
          Spacer(Modifier.width(12.dp))
          Column {
            Text(
              text = selectedFileName ?: "Archive",
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
            )
            Text(
              text = stringResource(R.string.supported_formats_hint),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
            )
          }
        }
        Spacer(Modifier.width(10.dp))
        OutlinedButton(
          onClick = onPickFileClick,
          modifier = Modifier.testTag("pick_zip_button"),
          shape = RoundedCornerShape(12.dp),
        ) {
          Text("Change")
        }
      }
    }
  }
}

@Composable
private fun FeatureMiniPill(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  label: String,
) {
  Surface(
    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
    shape = CircleShape,
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(14.dp),
      )
      Spacer(Modifier.width(5.dp))
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurface,
      )
    }
  }
}

@Composable
fun SigningPipelineProgressCard(
  stage: BuildStage,
  progress: Float,
  modifier: Modifier = Modifier,
) {
  val animatedProgress by
    animateFloatAsState(
      targetValue = progress.coerceIn(0f, 1f),
      animationSpec = spring(),
      label = "build_progress",
    )

  Surface(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(20.dp),
    color = MaterialTheme.colorScheme.surfaceContainer,
    tonalElevation = 2.dp,
  ) {
    Column(modifier = Modifier.padding(18.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = stage.label,
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = "${(animatedProgress * 100).toInt()}%",
          fontFamily = MonoFontFamily,
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.primary,
        )
      }
      Spacer(Modifier.height(10.dp))
      LinearProgressIndicator(
        progress = { animatedProgress },
        modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceVariant,
      )
      Spacer(Modifier.height(12.dp))
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        StageDot("Extract", stage.ordinal >= BuildStage.EXTRACTING.ordinal)
        StageDot("Align", stage.ordinal >= BuildStage.ALIGNING.ordinal)
        StageDot("v1 Sign", stage.ordinal >= BuildStage.SIGNING_V1.ordinal)
        StageDot("v2 Sign", stage.ordinal >= BuildStage.SIGNING_V2.ordinal)
      }
    }
  }
}

@Composable
private fun StageDot(label: String, reached: Boolean) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(
      imageVector = Icons.Rounded.CheckCircle,
      contentDescription = null,
      tint =
        if (reached) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outline,
      modifier = Modifier.size(14.dp),
    )
    Spacer(Modifier.width(4.dp))
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color =
        if (reached) MaterialTheme.colorScheme.onSurface
        else MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}
