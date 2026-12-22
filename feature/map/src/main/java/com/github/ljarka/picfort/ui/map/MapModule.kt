package com.github.ljarka.picfort.ui.map

import android.os.SystemClock
import android.util.Log
import com.github.ljarka.picfort.core.model.CurrentLocation
import com.github.ljarka.picfort.core.model.LocationSharing
import com.github.ljarka.picfort.core.model.NotificationChecker
import com.github.ljarka.picfort.core.network.AccessTokenStore
import com.github.ljarka.picfort.core.network.AppScope
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope

@Module
@InstallIn(SingletonComponent::class)
internal object MapModule {
    @Provides
    @Singleton
    fun locationReporter(
        api: LocationsApi,
        phone: AndroidPhoneLocation,
        store: PreferencesLocationSharingStore,
        tokens: AccessTokenStore,
        @AppScope appScope: CoroutineScope,
    ): LocationReporter = LocationReporter(
        backend = api,
        phone = phone,
        store = store,
        account = { Account(tokens.userId, tokens.accessToken) },
        scope = appScope,
        elapsed = SystemClock::elapsedRealtime,
        log = { Log.i("LocationReporter", it) },
    )

    @Provides
    @IntoSet
    fun locationChecker(reporter: LocationReporter): NotificationChecker = reporter

    @Provides
    fun familyPositions(api: LocationsApi): FamilyPositionsBackend = api

    @Provides
    fun currentLocation(here: HereNow): CurrentLocation = here

    @Provides
    fun mapPreferences(store: PhoneMapPreferences): MapPreferences = store

    @Provides
    fun locationSharing(reporter: LocationReporter): LocationSharing = reporter
}
