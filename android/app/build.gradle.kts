import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File

plugins {
    alias(libs.plugins.android.application)
}

@CacheableTask
abstract class GenerateKindleCheckerScriptTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val wishlistRepositoryJs: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val productRepositoryJs: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val kindleBookFilterJs: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val priceCalculatorJs: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val wishlistOrchestratorJs: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val itemRendererJs: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val progressIndicatorJs: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val importPattern = Regex("""(?m)^\s*import\s+.*?;\s*$""")
        val exportPattern = Regex("""(?m)^export\s+(?=(?:async\s+)?function\b|const\b|let\b|var\b|class\b)""")

        fun transformModule(file: File, exportedSymbols: List<String>): String {
            val raw = file.readText(Charsets.UTF_8)
            val cleaned = raw
                .replace("\r\n", "\n")
                .replace(importPattern, "")
                .replace(exportPattern, "")
            val exportsObj = exportedSymbols.joinToString(", ") { "$it: $it" }
            return buildString {
                appendLine(cleaned)
                appendLine("return { $exportsObj };")
            }
        }

        val bundle = buildString {
            appendLine("// Generated from implementation/src/ by Gradle. Do not edit directly.")
            appendLine("(function(global) {")
            appendLine("  'use strict';")
            appendLine("  if (global.__kindleCheckerLoaded) { return; }")
            appendLine("  global.__kindleCheckerLoaded = true;")
            appendLine()
            appendLine("  var WishlistRepository = (function() {")
            appendLine(transformModule(wishlistRepositoryJs.get().asFile, listOf("getAllItems")).prependIndent("    "))
            appendLine("  })();")
            appendLine()
            appendLine("  var ProductRepository = (function() {")
            appendLine(transformModule(productRepositoryJs.get().asFile, listOf("fetchProductInfo")).prependIndent("    "))
            appendLine("  })();")
            appendLine()
            appendLine("  var KindleBookFilter = (function() {")
            appendLine(transformModule(kindleBookFilterJs.get().asFile, listOf("filter")).prependIndent("    "))
            appendLine("  })();")
            appendLine()
            appendLine("  var PriceCalculator = (function() {")
            appendLine(transformModule(priceCalculatorJs.get().asFile, listOf("calculate")).prependIndent("    "))
            appendLine("  })();")
            appendLine()
            appendLine("  var WishlistOrchestrator = (function(fetchProductInfo, calculate) {")
            appendLine(transformModule(wishlistOrchestratorJs.get().asFile, listOf("run")).prependIndent("    "))
            appendLine("  })(ProductRepository.fetchProductInfo, PriceCalculator.calculate);")
            appendLine()
            appendLine("  var ItemRenderer = (function() {")
            appendLine(transformModule(itemRendererJs.get().asFile, listOf("render", "renderError")).prependIndent("    "))
            appendLine("  })();")
            appendLine()
            appendLine("  var ProgressIndicator = (function() {")
            appendLine(transformModule(progressIndicatorJs.get().asFile, listOf("init", "update", "complete")).prependIndent("    "))
            appendLine("  })();")
            appendLine()
            appendLine(
                """
                global.__kindleCheckerModules = {
                  WishlistRepository: WishlistRepository,
                  ProductRepository: ProductRepository,
                  KindleBookFilter: KindleBookFilter,
                  PriceCalculator: PriceCalculator,
                  WishlistOrchestrator: WishlistOrchestrator,
                  ItemRenderer: ItemRenderer,
                  ProgressIndicator: ProgressIndicator
                };

                function notifyAndroid(state, current, total, success) {
                  try {
                    if (global.KindleCheckerAndroid && typeof global.KindleCheckerAndroid.onScanStateChanged === 'function') {
                      global.KindleCheckerAndroid.onScanStateChanged(String(state), Number(current) || 0, Number(total) || 0, Number(success) || 0);
                    }
                  } catch (e) {
                    console.warn('[KindleChecker] Android bridge error:', e);
                  }
                }

                var processedElements = new Set();
                var isScanning = false;

                async function processItems(items) {
                  if (isScanning) return;
                  var newItems = items.filter(function(entry) { return !processedElements.has(entry.element); });
                  if (newItems.length === 0) return;

                  var kindleItems = KindleBookFilter.filter(newItems);
                  if (kindleItems.length === 0) {
                    notifyAndroid('empty', 0, 0, 0);
                    return;
                  }

                  kindleItems.forEach(function(entry) { processedElements.add(entry.element); });

                  isScanning = true;
                  var total = kindleItems.length;
                  ProgressIndicator.init(total);
                  notifyAndroid('scanning', 0, total, 0);

                  try {
                    await WishlistOrchestrator.run(kindleItems, {
                      onRender: function(element, calcData) { ItemRenderer.render(element, calcData); },
                      onError: function(element) { ItemRenderer.renderError(element); },
                      onProgress: function(current, t) {
                        ProgressIndicator.update(current, t);
                        notifyAndroid('scanning', current, t, 0);
                      },
                      onComplete: function(success, t) {
                        ProgressIndicator.complete(success, t);
                        notifyAndroid('complete', t, t, success);
                      }
                    });
                  } finally {
                    isScanning = false;
                  }
                }

                function ensureObserver() {
                  if (global.__kindleCheckerObserver) return;
                  var debounceTimer = null;
                  var observer = new MutationObserver(function() {
                    if (debounceTimer) clearTimeout(debounceTimer);
                    debounceTimer = setTimeout(function() {
                      processItems(WishlistRepository.getAllItems());
                    }, 600);
                  });

                  var container =
                    document.querySelector('#g-items') ||
                    document.querySelector('#wl-item-view') ||
                    document.querySelector('[id*="wishlist-page-"]') ||
                    document.querySelector('.g-list-grid') ||
                    document.body;

                  if (container) {
                    observer.observe(container, { childList: true, subtree: true });
                    global.__kindleCheckerObserver = observer;
                  }
                }

                global.__kindleCheckerRun = async function(options) {
                  try {
                    var force = Boolean(options && options.force);
                    if (force && !isScanning) {
                      processedElements.clear();
                      document.querySelectorAll('.kc-host').forEach(function(el) { el.remove(); });
                    }
                    ensureObserver();
                    await processItems(WishlistRepository.getAllItems());
                  } catch (err) {
                    console.error('[KindleChecker] 予期せぬエラー:', err);
                    notifyAndroid('error', 0, 0, 0);
                  }
                };
                """.trimIndent().prependIndent("  ")
            )
            appendLine("})(window);")
        }

        val outDir = outputDir.get().asFile
        outDir.mkdirs()
        outDir.resolve("kindle_checker.js").writeText(bundle, Charsets.UTF_8)
    }
}

val sharedJsRoot = rootProject.projectDir.resolve("../implementation/src")

val generateKindleCheckerScript = tasks.register<GenerateKindleCheckerScriptTask>("generateKindleCheckerScript") {
    wishlistRepositoryJs.set(sharedJsRoot.resolve("data/WishlistRepository.js"))
    productRepositoryJs.set(sharedJsRoot.resolve("data/ProductRepository.js"))
    kindleBookFilterJs.set(sharedJsRoot.resolve("domain/KindleBookFilter.js"))
    priceCalculatorJs.set(sharedJsRoot.resolve("domain/PriceCalculator.js"))
    wishlistOrchestratorJs.set(sharedJsRoot.resolve("domain/WishlistOrchestrator.js"))
    itemRendererJs.set(sharedJsRoot.resolve("content/ItemRenderer.js"))
    progressIndicatorJs.set(sharedJsRoot.resolve("content/ProgressIndicator.js"))
    outputDir.set(layout.buildDirectory.dir("generated/assets/kindleChecker"))
}

android {
    namespace = "com.kindlechecker.android"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.kindlechecker.android"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(
            generateKindleCheckerScript,
            GenerateKindleCheckerScriptTask::outputDir
        )
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.ktx)
    testImplementation(libs.junit)
}
