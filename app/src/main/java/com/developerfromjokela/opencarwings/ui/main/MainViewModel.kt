
package com.developerfromjokela.opencarwings.ui.main

import android.location.Geocoder
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.application
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.developerfromjokela.opencarwings.BuildConfig
import com.developerfromjokela.opencarwings.OpenCARWINGS
import com.developerfromjokela.opencarwings.R
import com.developerfromjokela.opencarwings.ui.elements.quickactions.ChargingQuickAction
import com.developerfromjokela.opencarwings.ui.elements.quickactions.ClimateQuickAction
import com.developerfromjokela.opencarwings.ui.elements.quickactions.HornLightQuickAction
import com.developerfromjokela.opencarwings.ui.elements.quickactions.LockQuickAction
import com.developerfromjokela.opencarwings.ui.elements.quickactions.PlugQuickAction
import com.developerfromjokela.opencarwings.ui.elements.quickactions.QuickAction
import com.developerfromjokela.opencarwings.ui.elements.quickactions.UnlockQuickAction
import com.developerfromjokela.opencarwings.utils.CustomDateUtils.formatMinutesToDuration
import com.developerfromjokela.opencarwings.utils.LocaleUnitUtils
import com.developerfromjokela.opencarwings.utils.PreferencesHelper
import com.developerfromjokela.opencarwings.utils.ServerBaseURLUtils
import com.developerfromjokela.opencarwings.utils.ServerUtils.getErrorCodeFromResponse
import com.developerfromjokela.opencarwings.websocket.WSClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openapitools.client.apis.AccountApi
import org.openapitools.client.apis.AlertsApi
import org.openapitools.client.apis.CarsApi
import org.openapitools.client.apis.TokenApi
import org.openapitools.client.infrastructure.ApiClient
import org.openapitools.client.infrastructure.ClientException
import org.openapitools.client.infrastructure.ServerException
import org.openapitools.client.models.AccountDetail
import org.openapitools.client.models.AlertHistory
import org.openapitools.client.models.ApiCommandCreateRequest
import org.openapitools.client.models.Car
import org.openapitools.client.models.CarSerializerList
import org.openapitools.client.models.SharedAccess
import org.openapitools.client.models.TokenBlacklist
import org.openapitools.client.models.TokenMetadataUpdate
import org.openapitools.client.models.TokenRefresh
import java.io.IOException
import java.math.BigDecimal
import java.text.DecimalFormat
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale


data class CarUiState(
    val accountInfo: AccountDetail? = null,
    val car: Car? = null,
    val cars: List<CarSerializerList> = emptyList(),
    val isCommandExecuting: Boolean = false,
    val selectedCarVin: String = "",
    val isFirstTimeLoading: Boolean = true,
    val isLoading: Boolean = false,
    val showPinPrompt: Boolean = false,
    val showSetupPinPrompt: Boolean = false,
    val pendingCommand: ApiCommandCreateRequest? = null,
    val isRefreshing: Boolean = false,
    val batteryPercent: String = "0%",
    val carStatus: String = "",
    val carImageResId: Int? = null,
    val rangeAcOn: String = "--",
    val rangeAcOff: String = "--",
    val activeSegments: Int = 0,
    val carGear: Int = 0,
    val isCharging: Boolean = false,
    val isChargingInterrupted: Boolean = false,
    val isRunning: Boolean = false,
    val isQuickCharging: Boolean = false,
    val isPluggedIn: Boolean = false,
    val isAcOn: Boolean = false,
    val carModel: String = "Unknown",
    val carName: String = "Unknown",
    val vin: String = "",
    val tcuId: String = "",
    val naviId: String = "",
    val tcuSoftware: String = "",
    val soh: String = "",
    val odometer: String = "",
    val capacityBars: String = "0 / 12",
    val batteryCapacity: String = "0.00 kWh",
    val lastUpdated: String = "",
    val cabinTemp: Pair<Double, String>? = null,
    val isPlugActionEnabled: Boolean = false,
    val menuItems: List<MenuItem> = emptyList(),
    val quickActions: List<QuickAction> = emptyList(),
    val genericError: Int? = null,
    val error: String? = null,
    val fatalError: Boolean = false,
    val forceLogout: Boolean = false,
    val sendSmsToNumber: String? = null,
    val signalDrawable: Int? = null,
    val carrier: String? = null,
    val sharedAccess: SharedAccess? = null,
    val sharedAccessEnds: String? = null
)

// Data class for RecyclerView menu items
data class MenuItem(val id: Int, val title: Int, val subTitle: String? = null, val icon: Int)

class MainViewModel(application: OpenCARWINGS, private val preferencesHelper: PreferencesHelper) : AndroidViewModel(application) {

    private val _uiState = MutableLiveData<CarUiState>()
    private val _carsState = MutableLiveData<List<CarSerializerList>>()

    val accountInfoState = MutableLiveData<AccountDetail>()
    val notificationsState = MutableLiveData<List<AlertHistory>>()
    val firstSocketConnection = MutableLiveData<Boolean>()
    val uiState: LiveData<CarUiState> get() = _uiState


    companion object {

        val Factory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(
                modelClass: Class<T>,
                extras: CreationExtras
            ): T {
                // Get the Application object from extras
                val application = checkNotNull(extras[APPLICATION_KEY])

                return MainViewModel(
                    (application as OpenCARWINGS),
                    application.preferencesHelper
                ) as T
            }
        }
    }

    init {
        // Initialize with loading state
        _uiState.value = CarUiState(isFirstTimeLoading = true)
        System.getProperties().setProperty(ApiClient.baseUrlKey, ServerBaseURLUtils.formatBaseURL(preferencesHelper.server))
        fetchInitialData()
    }

    fun smsSendingComplete() {
        _uiState.value = _uiState.value?.copy(sendSmsToNumber = null)
    }

    fun onRefresh() {
        viewModelScope.launch {
            _uiState.value = _uiState.value?.copy(isRefreshing = true)
            sendTCUCommand(ApiCommandCreateRequest(BigDecimal(1)))
        }
    }

    fun refreshCurrentCarInfo() {
        fetchCarData()
    }

    fun onChargeAction() {
        viewModelScope.launch {
            sendTCUCommand(ApiCommandCreateRequest(BigDecimal(2)))
        }
    }

    fun onAcAction() {
        viewModelScope.launch {
            sendTCUCommand(ApiCommandCreateRequest(BigDecimal(if (_uiState.value?.isAcOn == true) 4 else 3)))
        }
    }

    fun onCarChange() {
        _uiState.value = CarUiState(isFirstTimeLoading = true)
        fetchInitialData()
    }

    private fun checkOnDeviceSMS() {
        val onPhone = (_uiState.value?.car?.smsConfig as? Map<*, *>)
        if (onPhone?.getOrDefault("provider", "") == "ondevice") {
            val phoneNumber = onPhone.getOrDefault("phone", null) as? String?
            _uiState.value = _uiState.value?.copy(sendSmsToNumber = phoneNumber)
        }
    }

    fun resetReconnectionAttempts() {
        if (WSClient.getInstance().isReconnecting()) {
            WSClient.getInstance().connect()
        }
    }

    private fun sendTCUCommand(command: ApiCommandCreateRequest) {
        viewModelScope.launch {
            _uiState.value = _uiState.value?.copy(
                isRefreshing = true
            )
            checkOnDeviceSMS()

            try {
                ApiClient.apiKey["Authorization"] = preferencesHelper.accessToken ?: ""
                val car = withContext(Dispatchers.IO) {
                    CarsApi().apiCommandCreate(preferencesHelper.activeCarVin!!, command)
                }
                updateUiState(car.car)
            } catch (e: ClientException) {
                if (e.statusCode == 403) {
                    _uiState.value = _uiState.value?.copy(
                        isLoading = false,
                        isRefreshing = false,
                        fatalError = false,
                        showPinPrompt = accountInfoState.value?.isCommandPinSet == true,
                        showSetupPinPrompt = accountInfoState.value?.isCommandPinSet == false,
                        pendingCommand = command
                    )
                } else if (e.statusCode != 401) {
                    _uiState.value = _uiState.value?.copy(
                        isLoading = false,
                        isRefreshing = false,
                        fatalError = false,
                        error = getErrorCodeFromResponse(e.response, "Client error ${e.statusCode}"),
                        genericError = if (e.statusCode != 503) R.string.failure else R.string.server_unavailable
                    )
                } else {
                    // renew token
                    renewToken {
                        sendTCUCommand(command)
                    }
                }
            } catch (e: ServerException) {
                e.printStackTrace()
                _uiState.value = _uiState.value?.copy(
                    isLoading = false,
                    isRefreshing = false,
                    fatalError = false,
                    error = getErrorCodeFromResponse(e.response, "Server error ${e.statusCode}"),
                    genericError = if (e.statusCode != 503) R.string.failure else R.string.server_unavailable
                )
            } catch (e: Exception) {
                e.printStackTrace()
                _uiState.value = _uiState.value?.copy(
                    isLoading = false,
                    isRefreshing = false,
                    fatalError = false,
                    error = e.message,
                    genericError = R.string.internal_app_error
                )
            }
        }
    }

    private fun fetchCarData() {
        viewModelScope.launch {
            try {
                ApiClient.apiKey["Authorization"] = preferencesHelper.accessToken ?: ""
                val car = withContext(Dispatchers.IO) {
                    CarsApi().apiCarRead(preferencesHelper.activeCarVin!!)
                }
                val notifData = withContext(Dispatchers.IO) {
                    AlertsApi().apiAlertsRead(preferencesHelper.activeCarVin!!)
                }
                notificationsState.value = notifData
                updateUiState(car)
            } catch (e: ClientException) {
                if (e.statusCode != 401 && e.statusCode != 403) {
                    _uiState.value = _uiState.value?.copy(
                        isLoading = false,
                        isRefreshing = false,
                        fatalError = false,
                        error = getErrorCodeFromResponse(e.response, "Client error ${e.statusCode}"),
                        genericError = if (e.statusCode != 503) R.string.failure else R.string.server_unavailable
                    )
                } else {
                    // renew token
                    renewToken {
                        fetchCarData()
                    }
                }
            } catch (e: ServerException) {
                e.printStackTrace()
                _uiState.value = _uiState.value?.copy(
                    isLoading = false,
                    isRefreshing = false,
                    fatalError = false,
                    error = getErrorCodeFromResponse(e.response, "Server error ${e.statusCode}"),
                    genericError = if (e.statusCode != 503) R.string.failure else R.string.server_unavailable
                )
            } catch (e: Exception) {
                e.printStackTrace()
                _uiState.value = _uiState.value?.copy(
                    isLoading = false,
                    isRefreshing = false,
                    fatalError = false,
                    error = e.message,
                    genericError = R.string.internal_app_error
                )
            }
        }
    }

    fun updateAccountInfo() {
        viewModelScope.launch {
            try {
                ApiClient.apiKey["Authorization"] = preferencesHelper.accessToken ?: ""
                val accountInfo: AccountDetail = withContext(Dispatchers.IO) {
                    ApiClient.apiKey["Authorization"] = preferencesHelper.accessToken ?: ""
                    AccountApi().accountDetailList()
                }

                accountInfoState.value = accountInfo
            } catch (e: ClientException) {
                if (e.statusCode == 401 || e.statusCode == 403) {
                    renewToken {
                        updateAccountInfo()
                    }
                }
            } catch (e: ServerException) {
                e.printStackTrace()
                if (e.statusCode == 404)
                    return@launch
                _uiState.value = _uiState.value?.copy(
                    isLoading = false,
                    isRefreshing = false,
                    fatalError = false,
                    error = getErrorCodeFromResponse(e.response, "Server error ${e.statusCode}"),
                    genericError = if (e.statusCode != 503) R.string.failure else R.string.server_unavailable
                )
            } catch (e: Exception) {
                e.printStackTrace()
                _uiState.value = _uiState.value?.copy(
                    isLoading = false,
                    isRefreshing = false,
                    fatalError = false,
                    error = e.message,
                    genericError = R.string.internal_app_error
                )
            }
        }
    }

    fun updateTokenMeta(pushToken: String) {
        viewModelScope.launch {
            try {
                ApiClient.apiKey["Authorization"] = preferencesHelper.accessToken ?: ""
                withContext(Dispatchers.IO) {
                    TokenApi().apiTokenUpdateCreate(TokenMetadataUpdate(
                        pushNotificationKey = pushToken,
                        deviceOs = "Android ${Build.VERSION.RELEASE}",
                        deviceType = "fcm",
                        appVersion = BuildConfig.VERSION_NAME,
                        refresh = preferencesHelper.refreshToken ?: ""
                    ))
                }
            } catch (e: ClientException) {
                if (e.statusCode == 401 || e.statusCode == 403) {
                    renewToken {
                        updateTokenMeta(pushToken)
                    }
                }
            } catch (e: ServerException) {
                e.printStackTrace()
                _uiState.value = _uiState.value?.copy(
                    isLoading = false,
                    isRefreshing = false,
                    fatalError = false,
                    error = getErrorCodeFromResponse(e.response, "Server error ${e.statusCode}"),
                    genericError = if (e.statusCode != 503) R.string.failure else R.string.server_unavailable
                )
            } catch (e: Exception) {
                e.printStackTrace()
                _uiState.value = _uiState.value?.copy(
                    isLoading = false,
                    isRefreshing = false,
                    fatalError = false,
                    error = e.message,
                    genericError = R.string.internal_app_error
                )
            }
        }
    }

    fun signOut() {
        viewModelScope.launch {
            try {
                ApiClient.apiKey["Authorization"] = preferencesHelper.accessToken ?: ""
                withContext(Dispatchers.IO) {
                    TokenApi().apiTokenSignoutCreate(
                        TokenBlacklist(
                            refresh = preferencesHelper.refreshToken ?: ""
                        )
                    )
                }
            } catch (e: ClientException) {
                _uiState.value = _uiState.value?.copy(
                    isLoading = false,
                    isRefreshing = false,
                    fatalError = false,
                    error = getErrorCodeFromResponse(e.response, "Client error ${e.statusCode}"),
                    genericError = if (e.statusCode != 503) R.string.failure else R.string.server_unavailable
                )
            } catch (e: ServerException) {
                e.printStackTrace()
                _uiState.value = _uiState.value?.copy(
                    isLoading = false,
                    isRefreshing = false,
                    fatalError = false,
                    error = getErrorCodeFromResponse(e.response, "Server error ${e.statusCode}"),
                    genericError = if (e.statusCode != 503) R.string.failure else R.string.server_unavailable
                )
            } catch (e: Exception) {
                e.printStackTrace()
                _uiState.value = _uiState.value?.copy(
                    isLoading = false,
                    isRefreshing = false,
                    fatalError = false,
                    error = e.message,
                    genericError = R.string.internal_app_error
                )
            }
        }
    }

    public fun fetchInitialData(returningAfter404: Boolean = false) {
        firstSocketConnection.value = false
        viewModelScope.launch {
            try {
                ApiClient.apiKey["Authorization"] = preferencesHelper.accessToken ?: ""
                val carsList: List<CarSerializerList> = withContext(Dispatchers.IO) {
                    ApiClient.apiKey["Authorization"] = preferencesHelper.accessToken ?: ""
                    CarsApi().apiCarList()
                }

                _carsState.value = carsList

                updateAccountInfo()

                var selectedCarListItm = carsList.find { it.vin == preferencesHelper.activeCarVin }
                if (selectedCarListItm == null) {
                    selectedCarListItm = carsList.firstOrNull()
                }
                // No car
                if (selectedCarListItm == null) {
                    _uiState.value = _uiState.value?.copy(
                        isLoading = false,
                        isRefreshing = false,
                        error = null,
                        genericError = R.string.no_selected_car,
                        fatalError = true
                    )
                    return@launch
                }

                if (preferencesHelper.activeCarVin == null || preferencesHelper.activeCarVin!!.isEmpty())
                    preferencesHelper.activeCarVin = selectedCarListItm.vin

                val selectedCar: Car = withContext(Dispatchers.IO) {
                    CarsApi().apiCarRead(selectedCarListItm.vin)
                }

                val notifData = withContext(Dispatchers.IO) {
                    AlertsApi().apiAlertsRead(preferencesHelper.activeCarVin!!)
                }
                notificationsState.value = notifData

                updateUiState(selectedCar)

                // Start up websocket
                if (!WSClient.getInstance().isConnected()) {
                    WSClient.getInstance().configure(preferencesHelper.server?.replace("https://", "wss://")?.replace("http://", "ws://")+"/ws/notif/", preferencesHelper.accessToken ?: "")
                    WSClient.getInstance().connect()
                }
            } catch (e: ClientException) {
                if (e.statusCode == 404 && !returningAfter404) {
                    preferencesHelper.activeCarVin = _carsState.value?.first()?.vin
                    fetchInitialData(true)
                } else if (e.statusCode != 401 && e.statusCode != 403) {
                    _uiState.value = _uiState.value?.copy(
                        isLoading = false,
                        isRefreshing = false,
                        fatalError = true,
                        error = getErrorCodeFromResponse(e.response, "Client error ${e.statusCode}"),
                        genericError = if (e.statusCode != 503) R.string.failure else R.string.server_unavailable
                    )
                } else {
                    // renew token
                    renewToken {
                        fetchInitialData()
                    }
                }
            } catch (e: ServerException) {
                e.printStackTrace()
                _uiState.value = _uiState.value?.copy(
                    isLoading = false,
                    isRefreshing = false,
                    fatalError = true,
                    error = getErrorCodeFromResponse(e.response, "Server error ${e.statusCode}"),
                    genericError = if (e.statusCode != 503) R.string.failure else R.string.server_unavailable
                )
            } catch (e: Exception) {
                e.printStackTrace()
                _uiState.value = _uiState.value?.copy(
                    isLoading = false,
                    isRefreshing = false,
                    fatalError = true,
                    error = e.message,
                    genericError = R.string.internal_app_error
                )
            }
        }
    }

    private fun renewToken(retryFunc: () -> Unit) {
        viewModelScope.launch {
            try {
                ApiClient.apiKey["Authorization"] = preferencesHelper.accessToken ?: ""
                withContext(Dispatchers.IO) {
                    val result = TokenApi().apiTokenRefreshCreate(TokenRefresh(preferencesHelper.refreshToken ?: "", preferencesHelper.accessToken ?: ""))
                    preferencesHelper.accessToken = result.access
                    preferencesHelper.refreshToken = result.refresh
                }
                ApiClient.apiKey["Authorization"] = preferencesHelper.accessToken ?: ""
                retryFunc()
            } catch (e: ClientException) {
                if (e.statusCode != 401 && e.statusCode != 403) {
                    _uiState.value = _uiState.value?.copy(
                        isLoading = false,
                        isRefreshing = false,
                        fatalError = true,
                        error = getErrorCodeFromResponse(e.response, "Client error ${e.statusCode}"),
                        genericError = if (e.statusCode != 503) R.string.failure else R.string.server_unavailable
                    )
                } else {
                    // Refresh failed, destroy session and return to login
                    preferencesHelper.clearAll()
                    _uiState.value = CarUiState(forceLogout = true)
                }
            } catch (e: ServerException) {
                e.printStackTrace()
                _uiState.value = _uiState.value?.copy(
                    isLoading = false,
                    isRefreshing = false,
                    fatalError = true,
                    error = getErrorCodeFromResponse(e.response, "Server error ${e.statusCode}"),
                    genericError = if (e.statusCode != 503) R.string.failure else R.string.server_unavailable
                )
            } catch (e: Exception) {
                e.printStackTrace()
                _uiState.value = _uiState.value?.copy(
                    isLoading = false,
                    isRefreshing = false,
                    error = e.message,
                    fatalError = false,
                    genericError = R.string.internal_app_error
                )
            }
        }
    }

    fun updateUiState(car: Car) {
        val evInfo = car.evInfo
        val dateFormatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT);
        val lastUpdated = car.lastConnection?.atZoneSameInstant(ZoneId.systemDefault())
            ?.toLocalDateTime()?.format(dateFormatter)
            ?: "---"
        val sharedAccessEnds = car.sharedAccess?.accessEnd?.atZoneSameInstant(ZoneId.systemDefault())
            ?.toLocalDateTime()?.format(dateFormatter)

        // Map car color to drawable resource
        val carImageResId = when (car.color?.value) {
            "l_coulisred" -> R.drawable.l_coulisred
            "l_deepblue" -> R.drawable.l_deepblue
            "l_forgedbronze" -> R.drawable.l_forgedbronze
            "l_gunmetallic" -> R.drawable.l_gunmetallic
            "l_pearlwhite" -> R.drawable.l_pearlwhite
            "l_planetblue" -> R.drawable.l_planetblue
            "l_superblack" -> R.drawable.l_superblack
            "l2_pearlwhite" -> R.drawable.l2_pearlwhite
            "l2_gunmetallic" -> R.drawable.l2_gunmetallic
            "l2_jadefrostmetallic" -> R.drawable.l2_jadefrostmetallic
            "l2_superblack" -> R.drawable.l2_superblack
            "l2_vividblue" -> R.drawable.l2_vividblue
            "env200_white" -> R.drawable.env200_white
            else -> null
        }

        // Determine car status
        val carStatus = when {
            evInfo.chargingInterrupted == true -> application.getString(R.string.charging_interrupted)
            evInfo.quickCharging == true -> application.getString(R.string.quick_charging)
            evInfo.charging == true -> {
                var estimate: Int? = null
                if (evInfo.limitChgTime != 2047 && evInfo.limitChgTime != 4097) {
                    estimate = evInfo.limitChgTime
                }
                if (evInfo.fullChgTime != 2047 && evInfo.fullChgTime != 4097) {
                    estimate = evInfo.fullChgTime
                }
                if (evInfo.obc6kw != 2047 && evInfo.obc6kw != 4097) {
                    estimate = evInfo.obc6kw
                }
                if (estimate != null) {
                    application.getString(R.string.charging_estimation, formatMinutesToDuration(estimate))
                } else {
                    application.getString(R.string.charging)
                }
            }
            evInfo.pluggedIn == true -> application.getString(R.string.plugged_in)
            evInfo.carGear != 0 -> application.getString(R.string.driving)
            evInfo.carRunning == true -> application.getString(R.string.running)
            else -> application.getString(R.string.parked)
        }

        val kWhNew = (evInfo.maxGids?.times(80))
        val soh = evInfo.soh?.div(100.0)
        val cap = (soh?.let { kWhNew?.times(it) })?.div(1000.0)
        val batteryCapacity = DecimalFormat("0.##").format(cap) + " kWh"
        val soc = DecimalFormat("0.#").format(evInfo.socDisplay ?: evInfo.soc ?: 0.0) + "%"


        var carGeneration = "LEAF ZE0"

        if (!car.vin.startsWith("VZK")) {
            if (car.vehicleCode1 == 92 || car.vehicleCode1 == 146) {
                carGeneration = "LEAF AZE0"
            }

            if (car.tcuVer == "TCU032")
                carGeneration = "LEAF AZE0 (2016-17)"

            if (car.tcuVer == "TCU033")
                carGeneration = "LEAF ZE1"
        } else {
            carGeneration = "e-NV200"
            if (car.tcuVer == "TCU033")
                carGeneration = "e-NV200 40 kWh (2018+)"
        }

        val signalDrawable = when (car.signalLevel) {
            1 -> R.drawable.signal_1
            2 -> R.drawable.signal_2
            3 -> R.drawable.signal_3
            4 -> R.drawable.signal_3
            5 -> R.drawable.signal_4
            else -> R.drawable.signal_0
        }

        val (acOnVal, acOnUnit) = LocaleUnitUtils.convertDistance(evInfo.rangeAcon?.toDouble() ?: 0.0)
        val (acOffVal, acOffUnit) = LocaleUnitUtils.convertDistance(evInfo.rangeAcoff?.toDouble() ?: 0.0)
        val (odoVal, odoUnit) = LocaleUnitUtils.convertDistance(car.odometer?.toDouble() ?: 0.0)

        val temp: Pair<Double, String>? = when (car.tcuVer) {
            "TCU033" -> {
                LocaleUnitUtils.convertTemperature(car.evInfo.cabinTemp?.toDouble() ?: 0.0)
            }
            else -> null
        }

        _uiState.value = CarUiState(
            car = car,
            cars = _carsState.value ?: emptyList(),
            isFirstTimeLoading = false,
            isLoading = false,
            isRefreshing = false,
            signalDrawable = signalDrawable,
            carrier = car.carrier ?: "",
            isCommandExecuting = car.commandRequested == true,
            batteryPercent = soc,
            carStatus = carStatus,
            carImageResId = carImageResId,
            rangeAcOn = "${acOnVal.toInt()} $acOnUnit",
            rangeAcOff = "${acOffVal.toInt()} $acOffUnit",
            activeSegments = evInfo.chargeBars ?: 0,
            isCharging = evInfo.charging ?: false,
            isChargingInterrupted = evInfo.chargingInterrupted ?: false,
            isRunning = evInfo.carRunning ?: false,
            carGear = evInfo.carGear ?: 0,
            isQuickCharging = evInfo.quickCharging ?: false,
            isPluggedIn = evInfo.pluggedIn ?: false,
            isAcOn = evInfo.acStatus ?: false,
            carModel = "Nissan $carGeneration",
            carName = car.nickname ?: car.vin,
            vin = car.vin,
            tcuId = car.tcuModel ?: "",
            naviId = car.tcuSerial ?: "",
            odometer = "${odoVal.toInt()} $odoUnit",
            cabinTemp = temp,
            tcuSoftware = car.tcuVer ?: car.tcuVersion ?: "",
            soh = evInfo.soh?.let { "$it%" } ?: "",
            capacityBars = evInfo.capBars?.let { "$it / 12" } ?: "0 / 12",
            batteryCapacity = batteryCapacity,
            lastUpdated = lastUpdated,
            isPlugActionEnabled = evInfo.pluggedIn ?: false,
            menuItems = getMenuItems(car),
            quickActions = getQuickActions(car),
            sharedAccess = car.sharedAccess,
            sharedAccessEnds = sharedAccessEnds,
            error = null
        )
    }

    private fun getMenuItems(car: Car): List<MenuItem> {
        var geocodedLocation: String? = null
        val geocoder = Geocoder(application, Locale.getDefault())
        try {
            val addresses = geocoder.getFromLocation(car.location.lat?.toDouble() ?: 0.0, car.location.lon?.toDouble() ?: 0.0, 1)
            if (!addresses.isNullOrEmpty()) {
                val returnedAddress = addresses[0]
                if (returnedAddress.thoroughfare != null)
                    geocodedLocation = "${returnedAddress.thoroughfare} ${returnedAddress.subThoroughfare ?: returnedAddress.premises ?: ""}"
                else
                    geocodedLocation = returnedAddress.getAddressLine(0)
            }
        } catch (ignored: IOException) {
            ignored.printStackTrace()
        }
        val list = mutableListOf(
            MenuItem(1, R.string.ev_info, null, R.drawable.ic_ev_info),
            MenuItem(2, R.string.location, geocodedLocation, R.drawable.ic_location),
        )
        if (car.supportedCommands?.size != 0)
            list += MenuItem(5, R.string.timers, if (car.timerCommands.any { it.enabled == true }) application.getString(R.string.timers_active, car.timerCommands.filter { it.enabled == true }.size) else null , R.drawable.ic_timers)
        if (car.supportedCommands?.contains(5) == true)
            list += MenuItem(4, R.string.tcu_settings, null, R.drawable.ic_settings)
        if (car.tcuType == Car.TcuType.ficosa2016)
            list += MenuItem(6, R.string.veh_health, null, R.drawable.ic_veh_health)
        list += MenuItem(3, R.string.notifications, null, R.drawable.ic_notifications)
        return list
    }

    private fun sendCommand(commandId: Int, data:Map<String, Any>?): Boolean {
        viewModelScope.launch {
            val pendingCmd = ApiCommandCreateRequest(BigDecimal(commandId), data)
            if (_uiState.value?.car?.sensitiveCommands?.contains(commandId) == true && _uiState.value?.car?.commandPinEnforced == true) {
                // Show PIN
                _uiState.value = _uiState.value?.copy(showPinPrompt = accountInfoState.value?.isCommandPinSet == true,
                    showSetupPinPrompt = accountInfoState.value?.isCommandPinSet == false,
                    pendingCommand = pendingCmd)
                return@launch
            }
            _uiState.value = _uiState.value?.copy(showPinPrompt = false, showSetupPinPrompt = false, pendingCommand = null)
            sendTCUCommand(pendingCmd)
        }
        return true
    }

    fun pinEntered(pin: String) {
        if (_uiState.value?.pendingCommand != null) {
            sendTCUCommand(_uiState.value?.pendingCommand!!.copy(commandPin = pin))
            _uiState.value = _uiState.value?.copy(showPinPrompt = false, showSetupPinPrompt = false, pendingCommand = null)
        }
    }

    fun pinSetupComplete(pin: String) {
        updateAccountInfo()
        if (_uiState.value?.pendingCommand != null) {
            sendTCUCommand(_uiState.value?.pendingCommand!!.copy(commandPin = pin))
            _uiState.value = _uiState.value?.copy(showPinPrompt = false, showSetupPinPrompt = false, pendingCommand = null)
        }
    }

    private fun getQuickActions(car: Car): List<QuickAction> {
        val list = mutableListOf<QuickAction>()
        if (car.supportedCommands?.contains(7) == true)
            list.add(UnlockQuickAction { id, data -> sendCommand(id, data) })
        if (car.supportedCommands?.contains(8) == true)
            list.add(LockQuickAction { id, data -> sendCommand(id, data) })
        if (car.supportedCommands?.contains(2) == true)
            list.add(ChargingQuickAction { id, data -> sendCommand(id, data) })
        list.add(PlugQuickAction { id, data -> sendCommand(id, data) })
        if (car.supportedCommands?.contains(3) == true)
            list.add(ClimateQuickAction { id, data -> sendCommand(id, data) })
        if (car.supportedCommands?.contains(11) == true)
            list.add(HornLightQuickAction { id, data -> sendCommand(id, data) })
        return list
    }

}