package com.example.inchat.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.inchat.data.model.Presence
import com.example.inchat.data.model.User
import com.example.inchat.data.repository.ChatRequestRepository
import com.example.inchat.data.repository.ModerationRepository
import com.example.inchat.data.repository.PresenceRepository
import com.example.inchat.data.repository.UserRepository
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface PublicProfileUiState {

    data object Loading : PublicProfileUiState

    data class Success(
        val user: User
    ) : PublicProfileUiState

    data object NotFound : PublicProfileUiState

    data class Error(
        val message: String
    ) : PublicProfileUiState
}

class PublicProfileViewModel : ViewModel() {

    private val userRepository =
        UserRepository()

    private val chatRequestRepository =
        ChatRequestRepository()

    private val moderationRepository =
        ModerationRepository()

    private val _uiState =
        MutableStateFlow<PublicProfileUiState>(
            PublicProfileUiState.Loading
        )

    val uiState:
            StateFlow<PublicProfileUiState> =
        _uiState.asStateFlow()

    private val _presence =
        MutableStateFlow(
            Presence()
        )

    val presence:
            StateFlow<Presence> =
        _presence.asStateFlow()

    private val _canCall =
        MutableStateFlow<Boolean?>(null)

    val canCall:
            StateFlow<Boolean?> =
        _canCall.asStateFlow()

    private val _isBlocked =
        MutableStateFlow(false)

    val isBlocked:
            StateFlow<Boolean> =
        _isBlocked.asStateFlow()

    private var loadedProfileKey:
            String? = null

    private var presenceJob:
            Job? = null

    private var callEligibilityJob:
            Job? = null

    fun loadProfile(
        username: String,
        userId: String = ""
    ) {

        val normalizedUsername =
            username
                .trim()
                .removePrefix("@")

        val normalizedUserId =
            userId.trim()

        if (
            normalizedUsername.isBlank() &&
            normalizedUserId.isBlank()
        ) {

            _uiState.value =
                PublicProfileUiState.NotFound

            return
        }

        val normalizedKey =
            if (
                normalizedUserId.isNotBlank()
            ) {
                "id:" + normalizedUserId
            } else {
                "username:" + normalizedUsername.lowercase()
            }

        if (
            loadedProfileKey ==
            normalizedKey
        ) {
            (_uiState.value as? PublicProfileUiState.Success)?.user?.let { existingUser ->
                if (presenceJob?.isActive != true) {
                    presenceJob = viewModelScope.launch {
                        PresenceRepository
                            .observePresence(existingUser.uid)
                            .collect { presenceValue ->
                                _presence.value = presenceValue
                            }
                    }
                }
                if (callEligibilityJob?.isActive != true && _canCall.value == null) {
                    startCallEligibilityObserver(existingUser.uid)
                }
            }
            return
        }

        loadedProfileKey =
            normalizedKey

        presenceJob?.cancel()
        presenceJob = null
        callEligibilityJob?.cancel()
        callEligibilityJob = null
        _canCall.value = null
        _isBlocked.value = false
        _presence.value = Presence()
        _uiState.value = PublicProfileUiState.Loading

        viewModelScope.launch {

            try {

                /*
                 * Search results already load users through the shared
                 * UserRepository cache. When navigation provides the UID,
                 * read that cached user first so the profile can render
                 * immediately instead of waiting on the username index.
                 */
                val cachedUser =
                    if (
                        normalizedUserId.isNotBlank()
                    ) {
                        userRepository
                            .getUserByIdFast(
                                normalizedUserId
                            )
                    } else {
                        null
                    }

                val user =
                    cachedUser
                        ?: userRepository
                            .getUserByUsername(
                                normalizedUsername
                            )

                if (
                    user == null ||
                    user.username.isBlank()
                ) {

                    _uiState.value =
                        PublicProfileUiState.NotFound

                    return@launch
                }

                _uiState.value =
                    PublicProfileUiState
                        .Success(
                            user
                        )

                presenceJob =
                    launch {

                        PresenceRepository
                            .observePresence(
                                user.uid
                            )
                            .collect { presenceValue ->

                                _presence.value =
                                    presenceValue
                            }
                    }

                startCallEligibilityObserver(user.uid)

            } catch (e: Exception) {

                _uiState.value =
                    PublicProfileUiState.Error(
                        "Could not load this profile. Please try again."
                    )
            }
        }
    }

    private fun startCallEligibilityObserver(targetUid: String) {
        val currentUid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid
                .orEmpty()

        if (currentUid.isBlank() || currentUid == targetUid || targetUid.isBlank()) {
            _canCall.value = false
            _isBlocked.value = false
            return
        }

        callEligibilityJob?.cancel()
        callEligibilityJob =
            viewModelScope.launch {
                chatRequestRepository
                    .observeRequestState(
                        currentUserId = currentUid,
                        otherUserId = targetUid,
                    )
                    .collect { requestState ->
                        val (blockedByMe, blockedByThem) = coroutineScope {
                            val byMe = async {
                                runCatching {
                                    moderationRepository.isUserBlocked(
                                        currentUid,
                                        targetUid,
                                    )
                                }.getOrDefault(false)
                            }
                            val byThem = async {
                                runCatching {
                                    moderationRepository.isUserBlocked(
                                        targetUid,
                                        currentUid,
                                    )
                                }.getOrDefault(false)
                            }
                            byMe.await() to byThem.await()
                        }
                        val blocked = blockedByMe || blockedByThem
                        _isBlocked.value = blocked
                        _canCall.value = requestState.canCall && !blocked
                    }
            }
    }

    fun reset() {
        loadedProfileKey = null
        presenceJob?.cancel()
        presenceJob = null
        callEligibilityJob?.cancel()
        callEligibilityJob = null
        _canCall.value = null
        _isBlocked.value = false
        _presence.value = Presence()
        _uiState.value = PublicProfileUiState.Loading
    }

    override fun onCleared() {

        presenceJob?.cancel()
        presenceJob = null
        callEligibilityJob?.cancel()
        callEligibilityJob = null
    }
}
