package fr.penpenic.babyphone.role

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface RoleUiState {
    data object Loading : RoleUiState
    data class Ready(val role: Role?) : RoleUiState
}

class RoleViewModel(private val repository: RoleRepository) : ViewModel() {

    val state: StateFlow<RoleUiState> = repository.role
        .map<Role?, RoleUiState> { RoleUiState.Ready(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RoleUiState.Loading)

    fun choose(role: Role?) {
        viewModelScope.launch { repository.setRole(role) }
    }
}
