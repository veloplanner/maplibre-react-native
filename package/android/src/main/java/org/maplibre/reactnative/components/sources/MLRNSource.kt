package org.maplibre.reactnative.components.sources

import android.content.Context
import android.view.View
import com.facebook.react.bridge.ReactContext
import com.facebook.react.uimanager.UIManagerHelper
import com.facebook.react.uimanager.events.EventDispatcher
import org.maplibre.android.log.Logger
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.Source
import org.maplibre.reactnative.components.AbstractMapFeature
import org.maplibre.reactnative.components.layer.MLRNLayer
import org.maplibre.reactnative.components.mapview.MLRNMapView

abstract class MLRNSource<T : Source?>(
    context: Context?,
) : AbstractMapFeature(context) {
    protected var mMapView: MLRNMapView? = null

    protected var mMap: MapLibreMap? = null

    @JvmField
    protected var mID: String? = null

    @JvmField
    protected var source: T? = null

    protected var mLayers: MutableList<MLRNLayer> = ArrayList()
    private var mQueuedLayers: MutableList<MLRNLayer?>? = ArrayList()

    val eventDispatcher: EventDispatcher?
        get() {
            val reactContext = context as ReactContext

            return UIManagerHelper.getEventDispatcherForReactTag(reactContext, id)
        }

    val surfaceId: Int
        get() {
            val reactContext = context as ReactContext

            return UIManagerHelper.getSurfaceId(reactContext)
        }

    fun getID(): String = mID!!

    fun setID(id: String) {
        mID = id
    }

    fun getLayerIDs(): Array<String?> {
        val layerIDs: MutableList<String?> = ArrayList()

        for (i in mLayers.indices) {
            val layer = mLayers[i]
            layerIDs.add(layer.ID)
        }

        return layerIDs.toTypedArray<String?>()
    }

    val layerCount: Int
        get() {
            var totalCount = 0

            if (mQueuedLayers != null) {
                totalCount = mQueuedLayers!!.size
            }

            totalCount += mLayers.size
            return totalCount
        }

    override fun addToMap(mapView: MLRNMapView) {
        mMapView = mapView
        mMap = mapView.mapLibreMap
        mMap!!.getStyle { style ->
            val existingSource = style.getSourceAs<T?>(mID!!)
            if (existingSource != null) {
                source = existingSource
            } else {
                source = makeSource()
                style.addSource(source!!)
            }

            val queuedLayers = mQueuedLayers
            if (queuedLayers != null) { // first load
                for (i in queuedLayers.indices) {
                    addLayerToMap(queuedLayers[i], i)
                }
                mQueuedLayers = null
            } else if (mLayers.isNotEmpty()) { // handles the case of switching style url, but keeping layers on map
                for (i in mLayers.indices) {
                    addLayerToMap(mLayers[i], i)
                }
            }
        }
    }

    // For module calls that must reject rather than touch the renderer mailbox
    // (see MLRNMapView.isRendererAvailable). True when not attached to a map, so
    // callers fall through to their own not-attached handling.
    fun isRendererAvailable(): Boolean = mMapView?.isRendererAvailable() != false

    override fun removeFromMap(mapView: MLRNMapView) {
        if (mLayers.isNotEmpty()) {
            for (i in mLayers.indices) {
                val layer = mLayers[i]
                layer.removeFromMap(mapView)
            }
        }
        // Layers still queued stay queued: a style change before the first style has loaded
        // removes the source and adds it again, and addToMap can only add what's queued.
        // Cleared here, the source kept no layers for the rest of the map's life.
        if (mMap != null && source != null && mMap!!.style != null) {
            try {
                mMap!!.style!!.removeSource(source!!)
            } catch (ex: Throwable) {
                Logger.w(
                    LOG_TAG,
                    String.format("MLRNSource.removeFromMap: %s - %s", source, ex.message),
                    ex,
                )
            }
        }
    }

    fun addLayer(
        childView: View?,
        childPosition: Int,
    ) {
        if (childView !is MLRNLayer) {
            return
        }

        // mMap is set before the style has loaded; keep queueing until addToMap's
        // getStyle callback has flushed the queue, or the insert indexes past
        // mLayers and the layer would never reach the style anyway.
        val queuedLayers = mQueuedLayers
        if (queuedLayers != null) {
            queuedLayers.add(childPosition.coerceAtMost(queuedLayers.size), childView)
        } else {
            addLayerToMap(childView, childPosition)
        }
    }

    fun removeLayer(childPosition: Int) {
        val queuedLayers = mQueuedLayers
        val layer: MLRNLayer? =
            if (!queuedLayers.isNullOrEmpty()) {
                queuedLayers.getOrNull(childPosition)
            } else {
                mLayers.getOrNull(childPosition)
            }

        if (layer == null) return

        removeLayerFromMap(layer, childPosition)
    }

    fun getLayerAt(childPosition: Int): MLRNLayer? {
        val queuedLayers = mQueuedLayers
        if (!queuedLayers.isNullOrEmpty()) {
            return queuedLayers.getOrNull(childPosition)
        }

        return mLayers.getOrNull(childPosition)
    }

    protected fun addLayerToMap(
        layer: MLRNLayer?,
        childPosition: Int,
    ) {
        val mapView = mMapView ?: return
        if (layer == null) return

        if (mID != null) {
            layer.setSourceID(mID)
        }
        layer.addToMap(mapView)
        if (!mLayers.contains(layer)) {
            mLayers.add(childPosition.coerceAtMost(mLayers.size), layer)
        }
    }

    protected fun removeLayerFromMap(
        layer: MLRNLayer?,
        childPosition: Int,
    ) {
        val mapView = mMapView
        if (mapView != null && layer != null) {
            layer.removeFromMap(mapView)
        }
        if (mQueuedLayers != null && mQueuedLayers!!.isNotEmpty()) {
            mQueuedLayers!!.removeAt(childPosition)
        } else {
            mLayers.removeAt(childPosition)
        }
    }

    val style: Style?
        get() {
            if (mMap == null) return null

            return mMap!!.style
        }

    abstract fun makeSource(): T

    companion object {
        const val LOG_TAG: String = "MLRNSource"
    }
}
