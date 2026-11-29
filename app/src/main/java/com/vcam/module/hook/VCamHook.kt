package com.vcam.module.hook

import android.app.Application
import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.Camera
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.os.Build
import android.view.Surface
import android.view.SurfaceHolder
import com.vcam.module.VCamConfig
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.Collections
import java.util.WeakHashMap

class VCamHook : IXposedHookLoadPackage {

    @Volatile
    private var appContext: Context? = null

    private val surfaceRedirects = Collections.synchronizedMap(WeakHashMap<Surface, Surface>())
    private val activeFeeders = Collections.synchronizedList(mutableListOf<VirtualFrameFeeder>())
    private val dummyTextures = Collections.synchronizedList(mutableListOf<SurfaceTexture>())

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName == "com.vcam.module" || lpparam.packageName == "android") {
            return
        }

        captureAppContext()
        hookCamera2(lpparam.classLoader)
        hookCamera1(lpparam.classLoader)
    }

    private fun captureAppContext() {
        XposedHelpers.findAndHookMethod(
            Application::class.java,
            "onCreate",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    appContext = (param.thisObject as Application).applicationContext
                }
            }
        )
    }

    private fun hookCamera2(classLoader: ClassLoader) {
        val cameraDeviceImpl = XposedHelpers.findClassIfExists(
            "android.hardware.camera2.impl.CameraDeviceImpl",
            classLoader
        ) ?: return

        XposedBridge.hookAllMethods(
            cameraDeviceImpl,
            "createCaptureSession",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val ctx = appContext ?: return
                    val settings = VCamConfig.loadFromProvider(ctx) ?: return
                    if (!settings.enabled || param.args.isEmpty()) return

                    val firstArg = param.args[0]
                    if (firstArg is List<*>) {
                        @Suppress("UNCHECKED_CAST")
                        val surfaces = firstArg as List<Surface>
                        param.args[0] = replaceSurfaces(ctx, surfaces, settings)
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && firstArg is SessionConfiguration) {
                        val configs = firstArg.outputConfigurations
                        val updatedConfigs = ArrayList<OutputConfiguration>(configs.size)
                        for (config in configs) {
                            val origSurface = config.surface
                            if (origSurface != null) {
                                val dummy = createDummySurfaceAndFeed(ctx, origSurface, settings)
                                updatedConfigs.add(OutputConfiguration(dummy))
                            } else {
                                updatedConfigs.add(config)
                            }
                        }
                        val newSessionConfig = SessionConfiguration(
                            firstArg.sessionType,
                            updatedConfigs,
                            firstArg.executor,
                            firstArg.stateCallback
                        )
                        param.args[0] = newSessionConfig
                    }
                }
            }
        )

        XposedHelpers.findAndHookMethod(
            CaptureRequest.Builder::class.java,
            "addTarget",
            Surface::class.java,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val orig = param.args[0] as? Surface ?: return
                    val redirected = surfaceRedirects[orig]
                    if (redirected != null) {
                        param.args[0] = redirected
                    }
                }
            }
        )

        XposedHelpers.findAndHookMethod(
            cameraDeviceImpl,
            "close",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    stopAllFeeders()
                }
            }
        )
    }

    @Suppress("DEPRECATION")
    private fun hookCamera1(classLoader: ClassLoader) {
        var pendingPreviewSurface: Surface? = null

        XposedHelpers.findAndHookMethod(
            Camera::class.java,
            "setPreviewTexture",
            SurfaceTexture::class.java,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val ctx = appContext ?: return
                    val settings = VCamConfig.loadFromProvider(ctx) ?: return
                    if (!settings.enabled) return

                    val origTexture = param.args[0] as? SurfaceTexture ?: return
                    pendingPreviewSurface = Surface(origTexture)
                    val dummyTexture = SurfaceTexture(99).also { dummyTextures.add(it) }
                    param.args[0] = dummyTexture
                }
            }
        )

        XposedHelpers.findAndHookMethod(
            Camera::class.java,
            "setPreviewDisplay",
            SurfaceHolder::class.java,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val ctx = appContext ?: return
                    val settings = VCamConfig.loadFromProvider(ctx) ?: return
                    if (!settings.enabled) return

                    val holder = param.args[0] as? SurfaceHolder ?: return
                    pendingPreviewSurface = holder.surface
                }
            }
        )

        XposedHelpers.findAndHookMethod(
            Camera::class.java,
            "startPreview",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val ctx = appContext ?: return
                    val settings = VCamConfig.loadFromProvider(ctx) ?: return
                    if (!settings.enabled) return

                    val target = pendingPreviewSurface ?: return
                    val feeder = VirtualFrameFeeder(ctx, target, settings)
                    activeFeeders.add(feeder)
                    feeder.start()
                }
            }
        )

        XposedHelpers.findAndHookMethod(
            Camera::class.java,
            "release",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    stopAllFeeders()
                }
            }
        )
    }

    private fun replaceSurfaces(
        ctx: Context,
        surfaces: List<Surface>,
        settings: com.vcam.module.VCamSettings
    ): List<Surface> {
        val result = ArrayList<Surface>(surfaces.size)
        for (orig in surfaces) {
            result.add(createDummySurfaceAndFeed(ctx, orig, settings))
        }
        return result
    }

    private fun createDummySurfaceAndFeed(
        ctx: Context,
        originalSurface: Surface,
        settings: com.vcam.module.VCamSettings
    ): Surface {
        val dummyTexture = SurfaceTexture(100 + dummyTextures.size).apply {
            setDefaultBufferSize(1280, 720)
        }
        dummyTextures.add(dummyTexture)
        val dummySurface = Surface(dummyTexture)
        surfaceRedirects[originalSurface] = dummySurface

        val feeder = VirtualFrameFeeder(ctx, originalSurface, settings)
        activeFeeders.add(feeder)
        feeder.start()

        return dummySurface
    }

    private fun stopAllFeeders() {
        synchronized(activeFeeders) {
            activeFeeders.forEach { it.stop() }
            activeFeeders.clear()
        }
        synchronized(dummyTextures) {
            dummyTextures.forEach {
                try {
                    it.release()
                } catch (_: Throwable) {
                }
            }
            dummyTextures.clear()
        }
        surfaceRedirects.clear()
    }
}
