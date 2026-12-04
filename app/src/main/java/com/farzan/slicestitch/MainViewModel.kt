package com.farzan.slicestitch

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.farzan.slicestitch.data.ImageRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class EditState(
    val source: Bitmap? = null,
    /** Y coordinate (image pixels) of the top line of the slice to remove. */
    val topY: Float = 0f,
    /** Y coordinate (image pixels) of the bottom line of the slice to remove. */
    val bottomY: Float = 0f,
    val result: Bitmap? = null,
    val busy: Boolean = false,
    val message: String? = null,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableStateFlow(EditState())
    val state: StateFlow<EditState> = _state.asStateFlow()

    fun load(uri: Uri) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, message = null, result = null) }
            val bitmap = withContext(Dispatchers.IO) {
                ImageRepository.decodeScaled(getApplication(), uri)
            }
            if (bitmap == null) {
                _state.update { it.copy(busy = false, message = "Couldn't read that image.") }
            } else {
                _state.update {
                    it.copy(
                        source = bitmap,
                        topY = bitmap.height * 0.35f,
                        bottomY = bitmap.height * 0.65f,
                        busy = false,
                    )
                }
            }
        }
    }

    fun setTopY(y: Float) = _state.update { it.copy(topY = y) }

    fun setBottomY(y: Float) = _state.update { it.copy(bottomY = y) }

    fun resetLines() {
        val height = _state.value.source?.height ?: return
        _state.update { it.copy(topY = height * 0.35f, bottomY = height * 0.65f) }
    }

    fun stitch() {
        val current = _state.value
        val source = current.source ?: return
        if (current.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val result = withContext(Dispatchers.Default) {
                ImageRepository.stitch(source, current.topY, current.bottomY)
            }
            if (result == null) {
                _state.update {
                    it.copy(busy = false, message = "Nothing to remove — move the two lines apart first.")
                }
            } else {
                _state.update { it.copy(busy = false, result = result) }
            }
        }
    }

    /** Uses the stitched result as the new source so another slice can be removed. */
    fun useResultAsSource() {
        val result = _state.value.result ?: return
        _state.update {
            it.copy(
                source = result,
                topY = result.height * 0.35f,
                bottomY = result.height * 0.65f,
                result = null,
            )
        }
    }

    fun discardResult() {
        _state.update { it.copy(result = null) }
    }

    fun newImage() {
        _state.value = EditState()
    }

    fun saveResult() {
        val bitmap = _state.value.result ?: return
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val baseName = "slicestitch_" +
                SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val saved = withContext(Dispatchers.IO) {
                ImageRepository.saveToGallery(getApplication(), bitmap, baseName)
            }
            _state.update {
                it.copy(
                    busy = false,
                    message = if (saved) {
                        "Saved to Pictures/SliceStitch as $baseName.png"
                    } else {
                        "Couldn't save the image"
                    },
                )
            }
        }
    }

    suspend fun prepareShareFile(): File? = withContext(Dispatchers.IO) {
        _state.value.result?.let { ImageRepository.writeShareFile(getApplication(), it) }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }
}
