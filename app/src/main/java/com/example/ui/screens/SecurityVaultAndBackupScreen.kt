package com.example.ui.screens

import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.viewmodel.SecurityAndAdminViewModel

private tailrec fun Context.findFragmentActivity(): FragmentActivity? =
  when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
  }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SecurityVaultAndBackupScreen(
  viewModel: SecurityAndAdminViewModel,
  initialTab: Int = 0,
  onPlayVaultVideo: (uriString: String, title: String) -> Unit,
  onUpdateThermalAndCharging: (thermalEnabled: Boolean, requireCharging: Boolean) -> Unit,
  onBack: () -> Unit,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val activity = remember(context) { context.findFragmentActivity() }
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }
  var selectedTab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
  var showPinDialog by rememberSaveable { mutableStateOf(false) }
  var pendingShareCallback by remember { mutableStateOf<((String, String) -> Unit)?>(null) }

  DisposableEffect(activity) {
    val window = activity?.window
    window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    onDispose {
      window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
  }

  DisposableEffect(lifecycleOwner, viewModel) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_STOP) {
        viewModel.lockVault()
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(observer)
    }
  }

  val vaultVideoPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null) {
        viewModel.importVideoToVault(uri)
      }
    }

  val aesSharePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null) {
        pendingShareCallback?.invoke(uri.toString(), uri.lastPathSegment ?: "video.mp4")
        pendingShareCallback = null
      }
    }

  val saveDiagLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
      if (uri != null) viewModel.saveDiagnosticReportToSaf(uri)
    }

  val exportBackupLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
      if (uri != null) viewModel.exportFullBackup(uri)
    }

  val importBackupLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) viewModel.importFullBackup(uri)
    }

  LaunchedEffect(state.statusMessage) {
    val msg = state.statusMessage ?: return@LaunchedEffect
    snackbarHostState.showSnackbar(msg)
    viewModel.clearStatusMessage()
  }

  val tabs = listOf("الخزنة الخاصة", "مشاركة مشفّرة والبطارية", "التنظيف والنسخ الاحتياطي")

  Scaffold(
    snackbarHost = { SnackbarHost(snackbarHostState) },
    topBar = {
      TopAppBar(
        title = { Text("الأمان والحماية والإدارة الشاملة") },
        navigationIcon = {
          IconButton(onClick = onBack, modifier = Modifier.testTag("security_back_btn")) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
          }
        },
      )
    },
  ) { innerPadding ->
    Box(
      modifier = Modifier.fillMaxSize().padding(innerPadding),
      contentAlignment = Alignment.TopCenter,
    ) {
      Column(modifier = Modifier.fillMaxSize().widthIn(max = 760.dp)) {
        if (state.isBusy) {
          LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        TabRow(selectedTabIndex = selectedTab) {
          tabs.forEachIndexed { idx, label ->
            Tab(
              selected = selectedTab == idx,
              onClick = { selectedTab = idx },
              text = { Text(label, maxLines = 1) },
              modifier = Modifier.testTag("security_tab_$idx"),
            )
          }
        }
        when (selectedTab) {
          0 ->
            PrivateVaultTab(
              state = state,
              onRequestUnlockBiometric = {
                if (activity != null) {
                  launchBiometricPrompt(
                    activity = activity,
                    onSuccess = { viewModel.unlockVault() },
                    onFallbackToPin = { showPinDialog = true },
                    onError = { err ->
                      if (state.settings.vaultPinHash.isNotBlank()) showPinDialog = true
                      else {
                        viewModel.setOrUpdateVaultPin("") // triggers min length snackbar
                        showPinDialog = true
                      }
                      val _unused = err
                    },
                  )
                } else {
                  showPinDialog = true
                }
              },
              onOpenPinPrompt = { showPinDialog = true },
              onLockVault = viewModel::lockVault,
              onPickVideoForVault = {
                vaultVideoPicker.launch(
                  PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                )
              },
              onPlayVaultItem = { item ->
                viewModel.openVaultItemForPlayback(item, onPlayVaultVideo)
              },
              onRestoreVaultItem = viewModel::restoreVaultItem,
              onDeleteVaultItem = viewModel::deleteVaultItem,
              onEncryptedShareVaultItem = viewModel::createEncryptedShareFromVaultItem,
            )
          1 ->
            EncryptedShareAndBatteryTab(
              state = state,
              onPickVideoForEncryptedZip = { cb ->
                pendingShareCallback = cb
                aesSharePicker.launch(
                  PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                )
              },
              onCreateEncryptedZip = viewModel::createEncryptedShareZip,
              onRefreshHealth = viewModel::refreshDeviceHealth,
              onUpdateThermalAndCharging = onUpdateThermalAndCharging,
            )
          2 ->
            CleanerDiagnosticsAndBackupTab(
              state = state,
              onRefreshScan = viewModel::refreshStorageScan,
              onToggleCategory = viewModel::toggleCleanCategory,
              onCleanSelected = viewModel::cleanSelectedCategories,
              onGenerateDiagnosticLog = viewModel::exportDiagnosticReport,
              onSaveDiagnosticLogSaf = {
                saveDiagLauncher.launch("videhatak_diagnostics_${System.currentTimeMillis()}.txt")
              },
              onExportFullBackupSaf = {
                exportBackupLauncher.launch("videhatak_backup_${System.currentTimeMillis()}.zip")
              },
              onImportFullBackupSaf = {
                importBackupLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
              },
            )
        }
      }
    }
  }

  if (showPinDialog) {
    val hasExistingPin = state.settings.vaultPinHash.isNotBlank() && !state.vaultUnlocked
    var pinInput by remember { mutableStateOf("") }
    AlertDialog(
      onDismissRequest = { showPinDialog = false },
      title = {
        Text(if (hasExistingPin) "إدخال رمز القفل PIN" else "تعيين رمز قفل جديد للخزنة")
      },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            if (hasExistingPin) "أدخل رمز القفل الاحتياطي لفتح الخزنة:"
            else "أدخل رمز قفل مكوّن من 4 أرقام أو أحرف على الأقل لحفظه بتشفير PBKDF2:",
            style = MaterialTheme.typography.bodySmall,
          )
          OutlinedTextField(
            value = pinInput,
            onValueChange = { pinInput = it },
            label = { Text("رمز القفل PIN") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("vault_pin_input"),
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            if (hasExistingPin) {
              viewModel.verifyVaultPinAndUnlock(pinInput) { ok ->
                if (ok) showPinDialog = false
              }
            } else {
              viewModel.setOrUpdateVaultPin(pinInput)
              if (pinInput.trim().length >= 4) showPinDialog = false
            }
          },
          modifier = Modifier.testTag("vault_pin_confirm_btn"),
        ) {
          Text(if (hasExistingPin) "فتح" else "حفظ الرمز")
        }
      },
      dismissButton = {
        TextButton(onClick = { showPinDialog = false }) { Text("إلغاء") }
      },
    )
  }
}

private fun launchBiometricPrompt(
  activity: FragmentActivity,
  onSuccess: () -> Unit,
  onFallbackToPin: () -> Unit,
  onError: (String) -> Unit,
) {
  val bm = BiometricManager.from(activity)
  val authenticators =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    } else {
      BiometricManager.Authenticators.BIOMETRIC_WEAK
    }
  if (bm.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
    onFallbackToPin()
    return
  }

  val executor = ContextCompat.getMainExecutor(activity)
  val prompt =
    BiometricPrompt(
      activity,
      executor,
      object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
          onSuccess()
        }

        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
          when (errorCode) {
            BiometricPrompt.ERROR_NEGATIVE_BUTTON,
            BiometricPrompt.ERROR_NO_BIOMETRICS,
            BiometricPrompt.ERROR_HW_NOT_PRESENT,
            BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL -> onFallbackToPin()
            BiometricPrompt.ERROR_USER_CANCELED,
            BiometricPrompt.ERROR_CANCELED -> Unit
            else -> onError(errString.toString())
          }
        }
      },
    )

  val builder =
    BiometricPrompt.PromptInfo.Builder()
      .setTitle("فتح الخزنة الخاصة")
      .setSubtitle("تحقق عبر البصمة أو قفل الجهاز للوصول إلى ملفاتك المعزولة")
  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
    builder.setAllowedAuthenticators(authenticators)
  } else {
    builder.setNegativeButtonText("استخدام رمز القفل PIN")
  }
  prompt.authenticate(builder.build())
}
