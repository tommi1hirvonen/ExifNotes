package com.tommihirvonen.exifnotes.di.location

import android.app.Application
import com.google.android.libraries.places.api.Places
import com.google.android.libraries.places.api.model.AutocompletePrediction
import com.google.android.libraries.places.api.net.PlacesClient
import com.google.android.libraries.places.api.net.FindAutocompletePredictionsRequest
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

/** App-owned boundary around the SDK client, allowing view-model tests to avoid Google services. */
interface PlacesAutocompleteGateway {
    fun find(
        request: FindAutocompletePredictionsRequest,
        onSuccess: (List<AutocompletePrediction>) -> Unit,
        onFailure: (Exception) -> Unit
    )
}

@Singleton
class GooglePlacesAutocompleteGateway @Inject constructor(
    application: Application
) : PlacesAutocompleteGateway {
    private val client: PlacesClient by lazy { Places.createClient(application.applicationContext) }

    override fun find(
        request: FindAutocompletePredictionsRequest,
        onSuccess: (List<AutocompletePrediction>) -> Unit,
        onFailure: (Exception) -> Unit
    ) {
        client.findAutocompletePredictions(request)
            .addOnSuccessListener { onSuccess(it.autocompletePredictions) }
            .addOnFailureListener(onFailure)
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class PlacesAutocompleteModule {
    @Binds
    @Singleton
    abstract fun bindPlacesAutocompleteGateway(
        implementation: GooglePlacesAutocompleteGateway
    ): PlacesAutocompleteGateway
}
