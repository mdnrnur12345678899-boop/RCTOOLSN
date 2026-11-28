package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.UserPreferencesRepository
import com.example.data.local.UserPrefs
import com.example.data.model.RcHubResult
import com.example.data.remote.RcHubRepository
import com.example.ui.state.AppDestination
import com.example.ui.state.CreatedAccountRecord
import com.example.ui.state.MainUiState
import com.example.ui.state.RangesSubTab
import com.example.ui.state.WebAccountOutcome
import com.example.ui.state.WebTabSession
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.security.SecureRandom

sealed class WebViewCommand {
    data class GoBack(val tabId: Int) : WebViewCommand()
    data class GoForward(val tabId: Int) : WebViewCommand()
    data class Reload(val tabId: Int) : WebViewCommand()
    data class LoadUrl(val tabId: Int, val url: String) : WebViewCommand()
    data class ClearCookiesAndReload(val tabId: Int, val url: String) : WebViewCommand()
    data class DestroyTab(val tabId: Int) : WebViewCommand()
    data class FillPassword(val tabId: Int, val password: String, val copyToClipboard: Boolean = true) : WebViewCommand()
    data class FillPhone(val tabId: Int, val phone: String, val copyToClipboard: Boolean = true) : WebViewCommand()
    data class FillOtp(val tabId: Int, val otp: String) : WebViewCommand()
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val prefsRepo = UserPreferencesRepository(application.applicationContext)
    private val apiRepo = RcHubRepository()

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _webCommands = MutableSharedFlow<WebViewCommand>(extraBufferCapacity = 32)
    val webCommands: SharedFlow<WebViewCommand> = _webCommands.asSharedFlow()

    private val pollingJobs = mutableMapOf<Int, Job>()
    private val timerJobs = mutableMapOf<Int, Job>()
    private var nextTabId = 1

    init {
        viewModelScope.launch {
            val initial = prefsRepo.userPrefsFlow.first()
            _uiState.update {
                it.copy(
                    apiKey = initial.apiKey,
                    baseUrl = initial.baseUrl,
                    webCountText = initial.webCount.toString(),
                    inputRange = initial.inputRange,
                    inputPassword = initial.inputPassword,
                    autoRequestNumber = initial.autoRequestNumber
                )
            }
            checkApiHealth()
            if (initial.apiKey.isNotBlank()) {
                refreshBalance()
                loadLiveRanges()
            }
        }
    }

    fun navigateTo(destination: AppDestination) {
        _uiState.update { it.copy(currentDestination = destination) }
        if (destination == AppDestination.RANGES && _uiState.value.liveRanges.isEmpty() && _uiState.value.apiKey.isNotBlank()) {
            loadRangesForCurrentSubTab()
        } else if (destination == AppDestination.OTP_API && _uiState.value.otpHistory.isEmpty() && _uiState.value.apiKey.isNotBlank()) {
            loadOtpHistory()
        }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun showSnackbar(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    fun updateWebCountText(raw: String) {
        val digitsOnly = raw.filter { it.isDigit() }.take(1)
        val normalized = if (digitsOnly.isEmpty()) {
            ""
        } else {
            digitsOnly.toInt().coerceIn(1, 5).toString()
        }
        _uiState.update { it.copy(webCountText = normalized) }
        normalized.toIntOrNull()?.let { count ->
            viewModelScope.launch { prefsRepo.saveWebCount(count) }
        }
    }

    fun setWebCount(count: Int) {
        val clamped = count.coerceIn(1, 5)
        _uiState.update { it.copy(webCountText = clamped.toString()) }
        viewModelScope.launch { prefsRepo.saveWebCount(clamped) }
    }

    fun updateInputRange(range: String) {
        _uiState.update { it.copy(inputRange = range) }
        viewModelScope.launch { prefsRepo.saveInputRange(range) }
        val trimmed = range.trim()
        if (trimmed.isNotBlank() && _uiState.value.apiKey.isNotBlank()) {
            _uiState.value.webTabs.forEach { tab ->
                if (tab.allocatedNumber == null && !tab.isRequestingNumber) {
                    requestNumberForTab(tab.tabId)
                }
            }
        }
    }

    fun updateInputPassword(password: String) {
        _uiState.update { it.copy(inputPassword = password) }
        viewModelScope.launch { prefsRepo.saveInputPassword(password) }
        _uiState.value.webTabs.forEach { tab ->
            _webCommands.tryEmit(WebViewCommand.FillPassword(tab.tabId, password, copyToClipboard = false))
        }
    }

    fun generateStrongPassword() {
        val upper = "ABCDEFGHJKLMNPQRSTUVWXYZ"
        val lower = "abcdefghijkmnopqrstuvwxyz"
        val digits = "23456789"
        val symbols = "@#$%&*!"
        val all = upper + lower + digits + symbols
        val rng = SecureRandom()
        val chars = mutableListOf(
            upper[rng.nextInt(upper.length)],
            lower[rng.nextInt(lower.length)],
            digits[rng.nextInt(digits.length)],
            symbols[rng.nextInt(symbols.length)]
        )
        repeat(8) {
            chars += all[rng.nextInt(all.length)]
        }
        chars.shuffle(rng)
        updateInputPassword(chars.joinToString(""))
    }

    fun toggleAutoRequestNumber(enabled: Boolean) {
        _uiState.update { it.copy(autoRequestNumber = enabled) }
        viewModelScope.launch { prefsRepo.saveAutoRequestNumber(enabled) }
    }



    fun launchCreateAccount() {
        val count = _uiState.value.parsedWebCount
        if (_uiState.value.webCountText.isBlank()) {
            _uiState.update { it.copy(webCountText = count.toString()) }
        }

        // Clean up existing tabs and polling jobs before launching fresh batch
        android.webkit.CookieManager.getInstance().removeAllCookies(null)
        android.webkit.CookieManager.getInstance().flush()

        val oldIds = _uiState.value.webTabs.map { it.tabId }
        oldIds.forEach { id ->
            cancelPollingJobs(id)
            _webCommands.tryEmit(WebViewCommand.DestroyTab(id))
        }

        val newTabs = (1..count).map { index ->
            val id = nextTabId++
            WebTabSession(
                tabId = id,
                label = "Web $index",
                url = UserPrefs.TARGET_FACEBOOK_URL,
                pageTitle = "limited.facebook.com/reg/"
            )
        }

        _uiState.update {
            it.copy(
                webTabs = newTabs,
                activeTabId = newTabs.firstOrNull()?.tabId,
                currentDestination = AppDestination.HOME,
                snackbarMessage = null
            )
        }

        // Always auto-request number from Custom Range for each opened web tab
        if (_uiState.value.apiKey.isNotBlank()) {
            val range = _uiState.value.inputRange.trim()
            if (range.isNotBlank()) {
                newTabs.forEach { tab ->
                    requestNumberForTab(tab.tabId)
                }
            } else if (_uiState.value.liveRanges.isNotEmpty()) {
                val topRange = _uiState.value.liveRanges.first().range
                updateInputRange(topRange)
                newTabs.forEach { tab ->
                    requestNumberForTab(tab.tabId)
                }
            }
        }
        if (_uiState.value.inputPassword.isNotBlank()) {
            newTabs.forEach { tab ->
                _webCommands.tryEmit(WebViewCommand.FillPassword(tab.tabId, _uiState.value.inputPassword, copyToClipboard = false))
            }
        }
    }

    fun addExtraWebTab() {
        val current = _uiState.value.webTabs
        if (current.size >= 5) {
            showSnackbar("Maximum 5 separate Web tabs allowed")
            return
        }
        val id = nextTabId++
        val newTab = WebTabSession(
            tabId = id,
            label = "Web ${current.size + 1}",
            url = UserPrefs.TARGET_FACEBOOK_URL,
            pageTitle = "limited.facebook.com"
        )
        _uiState.update {
            it.copy(
                webTabs = current + newTab,
                activeTabId = id
            )
        }
    }

    fun selectWebTab(tabId: Int) {
        _uiState.update { it.copy(activeTabId = tabId) }
    }

    fun closeWebTab(tabId: Int) {
        cancelPollingJobs(tabId)
        _webCommands.tryEmit(WebViewCommand.DestroyTab(tabId))
        _uiState.update { state ->
            val remaining = state.webTabs.filterNot { it.tabId == tabId }
            val newActive = if (state.activeTabId == tabId) remaining.firstOrNull()?.tabId else state.activeTabId
            state.copy(
                webTabs = remaining,
                activeTabId = newActive
            )
        }
    }

    fun updateTabWebState(
        tabId: Int,
        url: String? = null,
        title: String? = null,
        progress: Int? = null,
        isLoading: Boolean? = null,
        canGoBack: Boolean? = null,
        canGoForward: Boolean? = null
    ) {
        _uiState.update { state ->
            state.copy(
                webTabs = state.webTabs.map { tab ->
                    if (tab.tabId == tabId) {
                        tab.copy(
                            url = url ?: tab.url,
                            pageTitle = title?.ifBlank { tab.pageTitle } ?: tab.pageTitle,
                            progress = progress ?: tab.progress,
                            isLoadingPage = isLoading ?: tab.isLoadingPage,
                            canGoBack = canGoBack ?: tab.canGoBack,
                            canGoForward = canGoForward ?: tab.canGoForward
                        )
                    } else {
                        tab
                    }
                }
            )
        }
    }

    fun sendWebGoBack(tabId: Int) {
        _webCommands.tryEmit(WebViewCommand.GoBack(tabId))
    }

    fun sendWebGoForward(tabId: Int) {
        _webCommands.tryEmit(WebViewCommand.GoForward(tabId))
    }

    fun sendWebReload(tabId: Int) {
        _webCommands.tryEmit(WebViewCommand.Reload(tabId))
    }

    fun sendWebResetSession(tabId: Int) {
        updateTab(tabId) {
            it.copy(
                accountOutcome = WebAccountOutcome.IN_PROGRESS,
                createdRecord = null,
                failureReason = null,
                errorMessage = null,
                statusMessage = null
            )
        }
        _webCommands.tryEmit(WebViewCommand.ClearCookiesAndReload(tabId, UserPrefs.TARGET_FACEBOOK_URL))
        showSnackbar("Cleared cookies & reloaded limited.facebook.com")
    }

    fun onWebAccountCreated(tabId: Int, cUser: String, fullCookie: String) {
        val currentState = _uiState.value
        val tab = currentState.webTabs.firstOrNull { it.tabId == tabId } ?: return
        if (tab.accountOutcome == WebAccountOutcome.SUCCESS && tab.createdRecord?.cUser == cUser) return
        if (currentState.createdAccounts.any { it.cUser == cUser }) return

        cancelPollingJobs(tabId)
        val number = tab.allocatedNumber?.let { it.fullNumber.ifBlank { "+${it.noPlusNumber}" } }.orEmpty()
        val record = CreatedAccountRecord(
            tabId = tabId,
            number = number,
            cUser = cUser,
            cookie = fullCookie,
            password = currentState.inputPassword
        )
        _uiState.update { state ->
            val updatedTabs = state.webTabs.map {
                if (it.tabId == tabId) {
                    it.copy(
                        accountOutcome = WebAccountOutcome.SUCCESS,
                        createdRecord = record,
                        failureReason = null,
                        isPollingOtp = false,
                        errorMessage = null,
                        statusMessage = "successfully created"
                    )
                } else {
                    it
                }
            }
            val dedupedHistory = listOf(record) + state.createdAccounts.filterNot {
                it.tabId == tabId && it.cUser == cUser
            }
            state.copy(
                webTabs = updatedTabs,
                createdAccounts = dedupedHistory
            )
        }
    }

    fun onWebAccountFailed(tabId: Int, reason: String) {
        val currentState = _uiState.value
        val tab = currentState.webTabs.firstOrNull { it.tabId == tabId } ?: return
        if (tab.accountOutcome == WebAccountOutcome.SUCCESS || tab.accountOutcome == WebAccountOutcome.FAILED) return

        cancelPollingJobs(tabId)
        val cleanReason = reason.trim().ifBlank { "Sorry, something went wrong" }
        updateTab(tabId) {
            it.copy(
                accountOutcome = WebAccountOutcome.FAILED,
                failureReason = cleanReason,
                isPollingOtp = false,
                errorMessage = "Failed: $cleanReason",
                statusMessage = "Failed"
            )
        }
    }

    fun onWebInvalidNumber(tabId: Int, reason: String) {
        val currentState = _uiState.value
        val tab = currentState.webTabs.firstOrNull { it.tabId == tabId } ?: return
        if (tab.accountOutcome != WebAccountOutcome.IN_PROGRESS) return
        if (tab.isRequestingNumber) return

        if (tab.invalidNumberRetries >= 10) {
            onWebAccountFailed(tabId, reason.ifBlank { "Invalid number limit reached" })
            return
        }

        cancelPollingJobs(tabId)
        updateTab(tabId) {
            it.copy(
                invalidNumberRetries = it.invalidNumberRetries + 1,
                allocatedNumber = null,
                isPollingOtp = false,
                pollElapsedSeconds = 0,
                receivedOtp = null,
                errorMessage = null,
                statusMessage = null
            )
        }
        requestNumberForTab(tabId)
    }

    fun setShowWebViews(show: Boolean) {
        _uiState.update { it.copy(showWebViews = show) }
    }

    fun clearCreatedAccounts() {
        _uiState.update { it.copy(createdAccounts = emptyList()) }
    }

    fun sendFillPasswordToWeb(tabId: Int) {
        val pass = _uiState.value.inputPassword
        if (pass.isBlank()) {
            showSnackbar("Enter Input Password on Home first")
            return
        }
        _webCommands.tryEmit(WebViewCommand.FillPassword(tabId, pass))
    }

    fun sendFillPhoneToWeb(tabId: Int) {
        val num = _uiState.value.webTabs.firstOrNull { it.tabId == tabId }?.allocatedNumber
        if (num == null) {
            showSnackbar("Request a number first")
            return
        }
        val phoneValue = num.fullNumber.ifBlank { "+${num.noPlusNumber}" }
        _webCommands.tryEmit(WebViewCommand.FillPhone(tabId, phoneValue, copyToClipboard = true))
    }

    fun requestNumberForTab(tabId: Int) {
        val state = _uiState.value
        val range = state.inputRange.trim()
        if (state.apiKey.isBlank()) {
            updateTab(tabId) {
                it.copy(
                    accountOutcome = WebAccountOutcome.FAILED,
                    failureReason = "Missing RCHUB API Key",
                    errorMessage = "Set your RCHUB API Key in OTP & API first"
                )
            }
            return
        }
        if (range.isBlank()) {
            updateTab(tabId) {
                it.copy(
                    accountOutcome = WebAccountOutcome.FAILED,
                    failureReason = "Range is empty",
                    errorMessage = "Enter a Range on Home or pick from Live Ranges"
                )
            }
            return
        }

        cancelPollingJobs(tabId)
        updateTab(tabId) {
            it.copy(
                accountOutcome = WebAccountOutcome.IN_PROGRESS,
                failureReason = null,
                isRequestingNumber = true,
                isPollingOtp = false,
                pollElapsedSeconds = 0,
                receivedOtp = null,
                errorMessage = null,
                statusMessage = "Requesting number on $range..."
            )
        }

        viewModelScope.launch {
            when (val res = apiRepo.requestNumber(state.baseUrl, state.apiKey, range)) {
                is RcHubResult.Success -> {
                    val numberData = res.data
                    val phoneValue = numberData.fullNumber.ifBlank { "+${numberData.noPlusNumber}" }
                    updateTab(tabId) {
                        it.copy(
                            isRequestingNumber = false,
                            allocatedNumber = numberData,
                            errorMessage = null,
                            statusMessage = "Allocated ${numberData.country.ifBlank { "Number" }}. Processing..."
                        )
                    }
                    if (phoneValue.isNotBlank()) {
                        _webCommands.tryEmit(WebViewCommand.FillPhone(tabId, phoneValue, copyToClipboard = false))
                    }
                    val queryNum = numberData.noPlusNumber.ifBlank { numberData.fullNumber }
                    if (queryNum.isNotBlank()) {
                        startOtpPollingForTab(tabId, queryNum)
                    }
                }
                is RcHubResult.OutOfStock -> {
                    updateTab(tabId) {
                        it.copy(
                            isRequestingNumber = false,
                            accountOutcome = WebAccountOutcome.FAILED,
                            failureReason = "Out of stock (4004) for range $range",
                            errorMessage = "Out of stock (4004) for range $range.",
                            statusMessage = "Failed"
                        )
                    }
                }
                is RcHubResult.Error -> {
                    updateTab(tabId) {
                        it.copy(
                            isRequestingNumber = false,
                            accountOutcome = WebAccountOutcome.FAILED,
                            failureReason = res.message,
                            errorMessage = res.message,
                            statusMessage = "Failed"
                        )
                    }
                }
                is RcHubResult.Waiting -> {
                    updateTab(tabId) {
                        it.copy(isRequestingNumber = false, statusMessage = res.message)
                    }
                }
            }
        }
    }

    fun startOtpPollingForTab(tabId: Int, number: String) {
        cancelPollingJobs(tabId)
        val baseUrl = _uiState.value.baseUrl
        val apiKey = _uiState.value.apiKey

        updateTab(tabId) {
            it.copy(
                isPollingOtp = true,
                pollElapsedSeconds = 0,
                errorMessage = null,
                statusMessage = "Listening for OTP (up to 180s)..."
            )
        }

        timerJobs[tabId] = viewModelScope.launch {
            var sec = 0
            while (isActive && sec < 180) {
                delay(1000L)
                sec++
                updateTab(tabId) { it.copy(pollElapsedSeconds = sec) }
            }
        }

        pollingJobs[tabId] = viewModelScope.launch {
            val deadline = System.currentTimeMillis() + 180_000L
            while (isActive && System.currentTimeMillis() < deadline) {
                when (val res = apiRepo.pollOtp(baseUrl, apiKey, number, waitSeconds = 25)) {
                    is RcHubResult.Success -> {
                        cancelPollingJobs(tabId)
                        updateTab(tabId) {
                            it.copy(
                                isPollingOtp = false,
                                receivedOtp = res.data,
                                statusMessage = "OTP received! Submitting...",
                                errorMessage = null
                            )
                        }
                        if (res.data.otp.isNotBlank()) {
                            _webCommands.tryEmit(WebViewCommand.FillOtp(tabId, res.data.otp))
                        }
                        refreshBalance()
                        loadOtpHistory()
                        return@launch
                    }
                    is RcHubResult.Waiting -> {
                        // Continue polling until deadline
                        delay(800L)
                    }
                    is RcHubResult.Error -> {
                        cancelPollingJobs(tabId)
                        updateTab(tabId) {
                            if (it.accountOutcome == WebAccountOutcome.SUCCESS) it else it.copy(
                                isPollingOtp = false,
                                accountOutcome = WebAccountOutcome.FAILED,
                                failureReason = res.message,
                                errorMessage = res.message,
                                statusMessage = "Failed"
                            )
                        }
                        return@launch
                    }
                    is RcHubResult.OutOfStock -> {
                        cancelPollingJobs(tabId)
                        updateTab(tabId) {
                            if (it.accountOutcome == WebAccountOutcome.SUCCESS) it else it.copy(
                                isPollingOtp = false,
                                accountOutcome = WebAccountOutcome.FAILED,
                                failureReason = res.message,
                                errorMessage = res.message,
                                statusMessage = "Failed"
                            )
                        }
                        return@launch
                    }
                }
            }
            cancelPollingJobs(tabId)
            updateTab(tabId) {
                if (it.receivedOtp == null && it.accountOutcome == WebAccountOutcome.IN_PROGRESS) {
                    it.copy(
                        isPollingOtp = false,
                        accountOutcome = WebAccountOutcome.FAILED,
                        failureReason = "OTP timed out (3 min)",
                        errorMessage = "OTP timed out (3 min)",
                        statusMessage = "Failed"
                    )
                } else it
            }
        }
    }

    fun stopOtpPollingForTab(tabId: Int) {
        cancelPollingJobs(tabId)
        updateTab(tabId) {
            it.copy(isPollingOtp = false, statusMessage = "OTP polling paused")
        }
    }

    private fun cancelPollingJobs(tabId: Int) {
        pollingJobs.remove(tabId)?.cancel()
        timerJobs.remove(tabId)?.cancel()
    }

    private fun updateTab(tabId: Int, transform: (WebTabSession) -> WebTabSession) {
        _uiState.update { state ->
            state.copy(
                webTabs = state.webTabs.map { if (it.tabId == tabId) transform(it) else it }
            )
        }
    }

    fun checkApiHealth() {
        val baseUrl = _uiState.value.baseUrl
        _uiState.update { it.copy(isCheckingHealth = true, healthError = null) }
        viewModelScope.launch {
            when (val res = apiRepo.checkHealth(baseUrl)) {
                is RcHubResult.Success -> {
                    _uiState.update {
                        it.copy(isCheckingHealth = false, apiHealth = res.data, healthError = null)
                    }
                }
                is RcHubResult.Error -> {
                    _uiState.update {
                        it.copy(isCheckingHealth = false, apiHealth = null, healthError = res.message)
                    }
                }
                else -> _uiState.update { it.copy(isCheckingHealth = false) }
            }
        }
    }

    fun refreshBalance() {
        val state = _uiState.value
        _uiState.update { it.copy(isLoadingBalance = true, balanceError = null) }
        viewModelScope.launch {
            when (val res = apiRepo.fetchBalance(state.baseUrl, state.apiKey)) {
                is RcHubResult.Success -> {
                    _uiState.update {
                        it.copy(isLoadingBalance = false, balance = res.data, balanceError = null)
                    }
                }
                is RcHubResult.Error -> {
                    _uiState.update {
                        it.copy(isLoadingBalance = false, balanceError = res.message)
                    }
                }
                else -> _uiState.update { it.copy(isLoadingBalance = false) }
            }
        }
    }

    fun selectRangesSubTab(tab: RangesSubTab) {
        _uiState.update { it.copy(selectedRangesTab = tab) }
        loadRangesForCurrentSubTab()
    }

    fun loadRangesForCurrentSubTab() {
        when (_uiState.value.selectedRangesTab) {
            RangesSubTab.LIVE_FB -> loadLiveRanges()
            RangesSubTab.ALL_RANGES -> loadAllRanges()
            RangesSubTab.SERVICES -> loadLiveServices()
            RangesSubTab.LIVE_FEED -> loadLiveFeed()
        }
    }

    fun loadLiveRanges() {
        val state = _uiState.value
        _uiState.update { it.copy(isLoadingRanges = true, rangesError = null) }
        viewModelScope.launch {
            when (val res = apiRepo.fetchLiveRanges(state.baseUrl, state.apiKey)) {
                is RcHubResult.Success -> {
                    _uiState.update { current ->
                        val top = res.data.firstOrNull()?.range.orEmpty()
                        val newRange = if (current.inputRange.isBlank() && top.isNotBlank()) {
                            top
                        } else current.inputRange
                        if (current.inputRange.isBlank() && top.isNotBlank()) {
                            viewModelScope.launch { prefsRepo.saveInputRange(top) }
                        }
                        current.copy(
                            isLoadingRanges = false,
                            liveRanges = res.data,
                            rangesError = null,
                            inputRange = newRange
                        )
                    }
                }
                is RcHubResult.Error -> {
                    _uiState.update {
                        it.copy(isLoadingRanges = false, rangesError = res.message)
                    }
                }
                else -> _uiState.update { it.copy(isLoadingRanges = false) }
            }
        }
    }

    fun loadAllRanges() {
        val state = _uiState.value
        _uiState.update { it.copy(isLoadingRanges = true, rangesError = null) }
        viewModelScope.launch {
            when (val res = apiRepo.fetchRangeList(state.baseUrl, state.apiKey)) {
                is RcHubResult.Success -> {
                    _uiState.update {
                        it.copy(isLoadingRanges = false, allRanges = res.data, rangesError = null)
                    }
                }
                is RcHubResult.Error -> {
                    _uiState.update {
                        it.copy(isLoadingRanges = false, rangesError = res.message)
                    }
                }
                else -> _uiState.update { it.copy(isLoadingRanges = false) }
            }
        }
    }

    fun loadLiveServices() {
        val state = _uiState.value
        _uiState.update { it.copy(isLoadingRanges = true, rangesError = null) }
        viewModelScope.launch {
            when (val res = apiRepo.fetchLiveServices(state.baseUrl, state.apiKey)) {
                is RcHubResult.Success -> {
                    _uiState.update {
                        it.copy(isLoadingRanges = false, liveServices = res.data, rangesError = null)
                    }
                }
                is RcHubResult.Error -> {
                    _uiState.update {
                        it.copy(isLoadingRanges = false, rangesError = res.message)
                    }
                }
                else -> _uiState.update { it.copy(isLoadingRanges = false) }
            }
        }
    }

    fun loadLiveFeed() {
        val state = _uiState.value
        _uiState.update { it.copy(isLoadingRanges = true, rangesError = null) }
        viewModelScope.launch {
            when (val res = apiRepo.fetchLiveFeed(state.baseUrl, state.apiKey)) {
                is RcHubResult.Success -> {
                    _uiState.update {
                        it.copy(isLoadingRanges = false, liveFeed = res.data, rangesError = null)
                    }
                }
                is RcHubResult.Error -> {
                    _uiState.update {
                        it.copy(isLoadingRanges = false, rangesError = res.message)
                    }
                }
                else -> _uiState.update { it.copy(isLoadingRanges = false) }
            }
        }
    }

    fun loadOtpHistory() {
        val state = _uiState.value
        _uiState.update { it.copy(isLoadingHistory = true, historyError = null) }
        viewModelScope.launch {
            when (val res = apiRepo.fetchOtpHistory(state.baseUrl, state.apiKey)) {
                is RcHubResult.Success -> {
                    _uiState.update {
                        it.copy(isLoadingHistory = false, otpHistory = res.data, historyError = null)
                    }
                }
                is RcHubResult.Error -> {
                    _uiState.update {
                        it.copy(isLoadingHistory = false, historyError = res.message)
                    }
                }
                else -> _uiState.update { it.copy(isLoadingHistory = false) }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        pollingJobs.values.forEach { it.cancel() }
        timerJobs.values.forEach { it.cancel() }
    }
}
