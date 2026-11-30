package com.mobilehost.app.feature.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.mobilehost.app.core.common.ProjectType
import com.mobilehost.app.ui.components.MHPrimaryButton
import com.mobilehost.app.ui.components.ScreenTopBar
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class CreateProjectViewModel @Inject constructor(
    private val repository: ProjectRepository
) : ViewModel() {
    suspend fun create(name: String, type: ProjectType, port: Int): Result<String> =
        repository.createProject(name, type, port).map { it.id }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateProjectScreen(
    onBack: () -> Unit,
    onCreated: (String) -> Unit,
    viewModel: CreateProjectViewModel = hiltViewModel()
) {
    var name by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(ProjectType.STATIC) }
    var typeMenuOpen by remember { mutableStateOf(false) }
    var portText by remember { mutableStateOf("8080") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar("Create Website", onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Website name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            ExposedDropdownMenuBox(
                expanded = typeMenuOpen,
                onExpandedChange = { typeMenuOpen = it }
            ) {
                OutlinedTextField(
                    value = type.name,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Project type") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(typeMenuOpen) },
                    modifier = Modifier.fillMaxWidth().menuAnchor()
                )
                ExposedDropdownMenu(
                    expanded = typeMenuOpen,
                    onDismissRequest = { typeMenuOpen = false }
                ) {
                    ProjectType.entries.forEach { candidate ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    when (candidate) {
                                        ProjectType.STATIC -> "STATIC — HTML/CSS/JS"
                                        ProjectType.PHP -> "PHP — needs a verified PHP package"
                                        ProjectType.NODE -> "NODE — needs a verified Node.js package"
                                        ProjectType.PYTHON -> "PYTHON — needs a verified Python package"
                                    }
                                )
                            },
                            onClick = { type = candidate; typeMenuOpen = false }
                        )
                    }
                }
            }
            OutlinedTextField(
                value = portText,
                onValueChange = { portText = it.filter { c -> c.isDigit() } },
                label = { Text("Internal port (1024–65535)") },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    fontFamily = com.mobilehost.app.ui.theme.Mono
                ),
                modifier = Modifier.fillMaxWidth()
            )
            if (type != ProjectType.STATIC) {
                Text(
                    "You can create the project now. Starting it requires the " +
                        "matching runtime package to be installed and Verified " +
                        "in Runtime Manager — until then Start fails honestly " +
                        "instead of pretending the app runs.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(4.dp))
            MHPrimaryButton(
                text = if (busy) "Creating…" else "Create Website",
                onClick = {
                    val port = portText.toIntOrNull()
                    if (port == null) {
                        error = "Enter a valid port"
                        return@MHPrimaryButton
                    }
                    busy = true
                    scope.launch {
                        viewModel.create(name, type, port)
                            .onSuccess { id -> onCreated(id) }
                            .onFailure { e ->
                                busy = false
                                error = e.message ?: "Could not create project"
                            }
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
