package os.kei.hyper.home.ui.main

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import os.kei.hyper.home.data.IconCapabilityStatus
import os.kei.hyper.home.data.InstalledIconCapability
import os.kei.hyper.home.data.SystemIconFallback
import os.kei.hyper.home.iconpack.CustomIconSelection
import os.kei.hyper.home.iconpack.CustomIconSnapshot
import os.kei.hyper.home.iconpack.ExtraIcon
import os.kei.hyper.home.iconpack.IconGenerationManifest
import os.kei.hyper.home.iconpack.IconMappingRule
import os.kei.hyper.home.iconpack.IconMaskPolicy
import os.kei.hyper.home.iconpack.IconPackDescriptor
import os.kei.hyper.home.iconpack.IconPackEntry
import os.kei.hyper.home.iconpack.IconPackFormat
import os.kei.hyper.home.iconpack.IconPackSource
import os.kei.hyper.home.iconpack.StoredIconPack
import os.kei.hyper.home.iconpack.SystemIconFallbackManifest

class AppIconProvenanceTest {
  @Test fun autoRefreshRequiresTheNewAppliedArchiveAndTheExactEditReceipt() {
    val pkg = "os.test.a"
    val item = CustomIconSelection(pkg, "A", os.kei.hyper.home.iconpack.AdaptiveEdit.SOURCE,
      "Original", "CIRCLE:79", "choice", "a".repeat(64), 42)
    val refresh = AppliedEditRefresh(item, 0, "before")
    val result = os.kei.hyper.home.status.NativeIconImportReport("request", 0, "source", "IMPORTED", "local")
    val digests = mapOf(pkg to item.digest)
    val current = browserSource(listOf(pkg), generation = IconGenerationManifest(customIconIdentity = CustomIconSnapshot.identityFor(digests)))
      .copy(mappingProvenancePresent = true, customDigests = digests,
        customAppliedNames = setOf(pkg), shapedNames = setOf(pkg))
    fun matches(target: AppliedEditRefresh = refresh, source: IconBrowserSource? = current,
      receipt: os.kei.hyper.home.status.NativeIconImportReport? = result) =
      target.matches("request", receipt, 0, "local", "rev", source)
    assertTrue(matches())
    assertFalse(matches(refresh.copy(previousRevision = "rev")))
    assertFalse(matches(refresh.copy(serial = -1)))
    assertFalse(matches(refresh.copy(selection = item.copy(sourceId = "other"))))
    assertFalse(matches(source = null))
    assertFalse(matches(source = current.copy(shapedNames = emptySet())))
    assertFalse(matches(source = current.copy(entries = emptyMap())))
    assertFalse(matches(source = current.copy(nativeNames = emptySet())))
    assertFalse(matches(source = current.copy(mappingProvenancePresent = false)))
    assertFalse(matches(source = current.copy(generation = null)))
    val generation = requireNotNull(current.generation)
    assertFalse(matches(source = current.copy(generation = generation.copy(customIconIdentity = null))))
    val multiple = digests + ("os.test.b" to "b".repeat(64))
    val withSecond = current.copy(generation = generation.copy(customIconIdentity = CustomIconSnapshot.identityFor(multiple)))
    assertFalse(matches(source = withSecond))
    assertFalse(matches(source = current.copy(customDigests = multiple)))
    assertTrue(matches(source = withSecond.copy(customDigests = multiple)))
    assertFalse(matches(source = current.copy(generation = generation.copy(preservedIconPackages = setOf(pkg)))))
    assertTrue(matches(source = current.copy(nativeNames = setOf(pkg),
      generation = generation.copy(preservedIconPackages = setOf("os.test.b")))))
    assertFalse(matches(source = current.copy(revision = "other")))
    assertFalse(matches(source = current.copy(customDigests = mapOf(pkg to "c".repeat(64)))))
    assertFalse(matches(source = current.copy(customAppliedNames = emptySet())))
    assertFalse(matches(receipt = result.copy(convertedReady = false)))
    assertFalse(matches(source = current.copy(invalidCustomDigests = true)))
    assertFalse(withSecond.confirmsEdit(item, null))
    val alias = "$pkg.Launcher"
    val target = refresh.copy(component = ".Launcher")
    val aliasSource = current.copy(entries = current.entries + (alias to IconPackEntry(alias, nativeName = alias)))
    assertTrue(matches(target, current))
    assertFalse(matches(target, aliasSource))
    val app = capability(pkg).copy(componentName = ".Launcher")
    fun origin(source: IconBrowserSource) = resolveAppIconProvenance(currentIconBrowserRow(app, source), source, item).origin
    assertEquals(IconOriginKind.PACK_REDRAWN, origin(aliasSource))
    val both = aliasSource.copy(customAppliedNames = setOf(pkg, alias), shapedNames = setOf(pkg, alias))
    assertTrue(matches(target, both))
    assertEquals(IconOriginKind.CUSTOM_ICON, origin(both))
    val stock = both.copy(nativeNames = setOf(pkg))
    assertFalse(matches(target, stock))
    assertEquals(IconOriginKind.APK_ORIGINAL, origin(stock))
    assertFalse(matches(receipt = null))
    assertFalse(matches(receipt = result.copy(token = "unrelated")))
    assertFalse(matches(receipt = result.copy(status = "UNCERTAIN")))
    assertTrue(matches(receipt = result.copy(status = "ALREADY_IMPORTED")))
    assertFalse(matches(receipt = result.copy(userId = 10)))
    assertFalse(matches(receipt = result.copy(localId = "another")))
    val emptyState = os.kei.hyper.home.status.IconImportLocalState(emptyMap(), emptyMap(), null, null, null, emptySet())
    assertFalse(refresh.terminated("request", emptyState))
    assertTrue(refresh.terminated("request", emptyState.copy(abandoned = setOf("request"))))
    assertTrue(refresh.terminated("request", emptyState.copy(pendingToken = "other", pendingSource = "src")))
    assertTrue(refresh.terminated("request", emptyState.copy(result = result.copy(status = "FAILED", localId = null))))
    assertTrue(refresh.terminated("request", emptyState.copy(result = result.copy(convertedReady = false))))
    assertFalse(refresh.terminated("request", emptyState.copy(result = result.copy(status = "IMPORTING", localId = null))))
    assertTrue(refresh.imported("request", emptyState.copy(result = result), 0))
    assertFalse(refresh.imported("request", emptyState.copy(pendingToken = "request", pendingSource = "src", result = result), 0))
  }

  @Test fun refreshFeedbackBelongsToOneProfileAndRevision() {
    val receipt = HomeViewModel.EditReceipt(10, "choice", "rev", 1)
    assertEquals(1, receipt.resultFor(10, "choice", "rev"))
    assertNull(receipt.resultFor(0, "choice", "rev"))
    assertNull(receipt.resultFor(10, "previous", "rev"))
    assertNull(receipt.resultFor(10, "choice", "other"))
  }

  @Test fun localChangesDoNotRelabelAnUnrelatedPublishedChoice() {
    val a = CustomIconSelection("os.test.a", "A", "id", "source", "art", "token", "a".repeat(64), 42)
    val b = a.copy(packageName = "os.test.b", digest = "b".repeat(64))
    val choices = listOf(a, b)
    val snapshot = CustomIconSnapshot(choices, emptyMap())
    val edited = listOf(a, b.copy(digest = "c".repeat(64)))
    val digests = choices.associate { it.packageName to it.digest }
    val legacy = browserSource(digests.keys.toList(), generation = IconGenerationManifest(customIconIdentity = snapshot.identity))
    val source = legacy.copy(customDigests = digests)
    assertEquals(mapOf(a.packageName to a), verifiedCustomSelections(source, edited))
    assertTrue(verifiedCustomSelections(source.copy(customDigests = digests - b.packageName), choices).isEmpty())
    assertTrue(verifiedCustomSelections(legacy.copy(invalidCustomDigests = true), choices).isEmpty())
    assertTrue(verifiedCustomSelections(legacy, edited).isEmpty())
    assertTrue(verifiedCustomSelections(null, choices).isEmpty())
    assertEquals(2, verifiedCustomSelections(legacy, choices).size)
  }

  private fun capability(pkg: String, fallbackRecommended: Boolean = false) = InstalledIconCapability(
    label = pkg,
    packageName = pkg,
    userId = 0,
    personalProfile = true,
    nightMode = IconCapabilityStatus.DETECTED,
    monochrome = IconCapabilityStatus.DETECTED,
    monochromeFallbackRecommended = fallbackRecommended,
  )

  private fun browserSource(
    names: List<String>,
    paletteNames: Set<String> = emptySet(),
    dynamicNames: Set<String> = emptySet(),
    formats: Map<String, IconResourceFormat> = emptyMap(),
    fallback: SystemIconFallbackManifest? = null,
    generation: IconGenerationManifest? = null,
    uncoveredMonetNames: Set<String> = emptySet(),
    synthesizedMonetNames: Set<String> = emptySet(),
    insetMonetNames: Set<String> = emptySet(),
    monetProvenancePresent: Boolean = false,
  ): IconBrowserSource {
    val entries = names.map { IconPackEntry(it, nativeName = it) }
    val record = StoredIconPack("test", "Test Pack", 0, IconPackFormat.MIUI_ICONS, File("unused"), null, 0, null)
    val pack = IconPackDescriptor("test", "Test Pack", IconPackFormat.MIUI_ICONS, IconPackSource.Imported(record), entries)
    return IconBrowserSource(
      revision = "rev",
      pack = pack,
      entries = entries.associateBy { it.nativeName!! },
      paletteNames = paletteNames,
      dynamicNames = dynamicNames,
      systemFallback = fallback,
      generation = generation,
      resourceFormats = formats,
      uncoveredMonetNames = uncoveredMonetNames,
      synthesizedMonetNames = synthesizedMonetNames,
      insetMonetNames = insetMonetNames,
      monetProvenancePresent = monetProvenancePresent,
    )
  }

  @Test fun distinguishesPreservedCustomExtraFallbackAndRedrawnOrigins() {
    val generation = IconGenerationManifest(
      schemaVersion = IconGenerationManifest.CURRENT_SCHEMA,
      preservedIconPackages = setOf("os.demo.preserved"),
      extraIconPackages = setOf(ExtraIcon.MT.packageName),
      colorOsPackages = setOf("os.demo.clock"),
      customIconIdentity = "a".repeat(64),
      monetUnadaptedIcons = true,
      monetFullBleedIconPadding = true,
      completeSystemIconConfig = true,
      iconMaskIdentity = IconMaskPolicy.DEFAULT_IDENTITY,
    )
    val fallback = SystemIconFallbackManifest(
      SystemIconFallback.perfect("HyperOS4"),
      setOf("os.demo.perfect"),
    )
    val allNames = listOf(
      "os.demo.preserved",
      "os.demo.custom",
      ExtraIcon.MT.packageName,
      "os.demo.clock",
      "os.demo.perfect",
      "os.demo.pack",
    )
    val source = browserSource(
      names = allNames,
      paletteNames = setOf("os.demo.pack"),
      dynamicNames = setOf("os.demo.clock"),
      formats = mapOf(
        "os.demo.pack" to IconResourceFormat.PALETTE_MAML,
        "os.demo.clock" to IconResourceFormat.FANCY_MAML,
        "os.demo.perfect" to IconResourceFormat.LAYER_ANIMATING,
      ),
      fallback = fallback,
      generation = generation,
      synthesizedMonetNames = setOf("os.demo.pack"),
      insetMonetNames = setOf("os.demo.pack"),
      monetProvenancePresent = true,
    )

    val preservedProv = resolveAppIconProvenance(
      currentIconBrowserRow(capability("os.demo.preserved"), source), source,
    )
    assertEquals(IconOriginKind.PRESERVED_ORIGINAL, preservedProv.origin)
    assertEquals(IconResourceFormat.APK_NATIVE, preservedProv.resourceFormat)
    assertTrue(KeiHomeTriggeredRule.PRESERVED_ORIGINAL in preservedProv.rules)

    val customSelection = CustomIconSelection(
      packageName = "os.demo.custom",
      appLabel = "Custom",
      sourceId = "lawnicons",
      sourceTitle = "Lawnicons",
      sourceEntry = "custom_icon",
      token = "11111111-1111-1111-1111-111111111111",
      digest = "b".repeat(64),
      bytes = 1234L,
    )
    val customProv = resolveAppIconProvenance(
      currentIconBrowserRow(capability("os.demo.custom"), source), source, customSelection,
    )
    assertEquals(IconOriginKind.CUSTOM_ICON, customProv.origin)
    assertEquals("Lawnicons", customProv.customSelection?.sourceTitle)
    assertTrue(KeiHomeTriggeredRule.CUSTOM_ICON_REPLACEMENT in customProv.rules)

    val extraProv = resolveAppIconProvenance(
      currentIconBrowserRow(capability(ExtraIcon.MT.packageName), source), source,
    )
    assertEquals(IconOriginKind.EXTRA_ICON, extraProv.origin)
    assertEquals(ExtraIcon.MT, extraProv.extraIcon)

    val clockProv = resolveAppIconProvenance(
      currentIconBrowserRow(capability("os.demo.clock"), source), source,
    )
    assertEquals(IconOriginKind.COLOR_OS_DYNAMIC, clockProv.origin)
    assertTrue(KeiHomeTriggeredRule.COLOR_OS_DYNAMIC_PORT in clockProv.rules)

    val perfectProv = resolveAppIconProvenance(
      currentIconBrowserRow(capability("os.demo.perfect"), source), source,
    )
    assertEquals(IconOriginKind.PERFECT_COMPLETION, perfectProv.origin)
    assertEquals(IconResourceFormat.LAYER_ANIMATING, perfectProv.resourceFormat)

    val packProv = resolveAppIconProvenance(
      currentIconBrowserRow(capability("os.demo.pack", fallbackRecommended = true), source),
      source,
      staticAppearanceEnabled = true,
    )
    assertEquals(IconOriginKind.PACK_REDRAWN, packProv.origin)
    assertEquals(IconResourceFormat.PALETTE_MAML, packProv.resourceFormat)
    assertTrue(KeiHomeTriggeredRule.GENERIC_MONET_SYNTHESIS in packProv.rules)
    assertTrue(KeiHomeTriggeredRule.MONET_FULL_BLEED_INSET in packProv.rules)
    assertTrue(KeiHomeTriggeredRule.ICON_SHAPE_MASK in packProv.rules)
    assertTrue(KeiHomeTriggeredRule.STATIC_APPEARANCE_DUAL_COPY in packProv.rules)
    assertTrue(KeiHomeTriggeredRule.MONOCHROME_QUALITY_GUARD in packProv.rules)
  }

  @Test fun distinguishesUncoveredApkMonetWrappedFromPackRedrawn() {
    val generation = IconGenerationManifest(
      schemaVersion = IconGenerationManifest.CURRENT_SCHEMA,
      activeLauncherTargets = setOf(
        "os.kei.hyper.home/os.kei.hyper.home.LauncherEntry",
        "com.example.packapp/com.example.packapp.MainActivity",
      ),
      monetUnadaptedIcons = true,
      monetFullBleedIconPadding = true,
    )
    val baseSource = browserSource(
      names = listOf("os.kei.hyper.home.LauncherEntry", "com.example.packapp"),
      paletteNames = setOf("os.kei.hyper.home.LauncherEntry", "com.example.packapp"),
      formats = mapOf(
        "os.kei.hyper.home.LauncherEntry" to IconResourceFormat.PALETTE_MAML,
        "com.example.packapp" to IconResourceFormat.PALETTE_MAML,
      ),
      generation = generation,
    )
    // Source pack only drew com.example.packapp, NOT os.kei.hyper.home.
    val originalPackRecord = StoredIconPack("orig", "Perfect", 0, IconPackFormat.MIUI_ICONS, File("unused"), null, 0, null)
    val originalPack = IconPackDescriptor(
      "orig",
      "Perfect",
      IconPackFormat.MIUI_ICONS,
      IconPackSource.Imported(originalPackRecord),
      listOf(IconPackEntry("com.example.packapp", nativeName = "com.example.packapp")),
    )
    val inferred = inferUncoveredMonetNames(baseSource, originalPack)
    assertEquals(setOf("os.kei.hyper.home.LauncherEntry"), inferred)

    val enrichedSource = baseSource.copy(uncoveredMonetNames = inferred)
    val keiHomeCap = capability("os.kei.hyper.home").copy(componentName = "os.kei.hyper.home.LauncherEntry")
    val keiHomeRow = currentIconBrowserRow(keiHomeCap, enrichedSource)
    assertTrue(keiHomeRow.uncoveredMonet)
    assertEquals(false, keiHomeRow.covered)
    val keiHomeProv = resolveAppIconProvenance(keiHomeRow, enrichedSource)
    assertEquals(IconOriginKind.APK_MONET_ADAPTED, keiHomeProv.origin)
    assertTrue(KeiHomeTriggeredRule.UNCOVERED_APK_MONET_WRAP in keiHomeProv.rules)
    assertEquals(false, KeiHomeTriggeredRule.GENERIC_MONET_SYNTHESIS in keiHomeProv.rules)

    val packAppRow = currentIconBrowserRow(capability("com.example.packapp"), enrichedSource)
    assertEquals(false, packAppRow.uncoveredMonet)
    assertTrue(packAppRow.covered)
    val packAppProv = resolveAppIconProvenance(packAppRow, enrichedSource)
    assertEquals(IconOriginKind.PACK_REDRAWN, packAppProv.origin)
    assertTrue(KeiHomeTriggeredRule.GENERIC_MONET_SYNTHESIS in packAppProv.rules)
  }

  @Test fun monetProvenanceManifestRoundTripsAndAvoidsFalseInsetOrSynthesisRules() {
    val expected = os.kei.hyper.home.iconpack.monet.PublishedGenericMonet.MonetProvenance(
      uncovered = setOf("com.example.unadapted"),
      synthesized = setOf("com.example.staticpack"),
      inset = setOf("com.example.fullbleed"),
    )
    val encoded = os.kei.hyper.home.iconpack.monet.PublishedGenericMonet.encodeProvenance(expected)
    assertEquals(expected, os.kei.hyper.home.iconpack.monet.PublishedGenericMonet.decodeProvenance(encoded))

    val generation = IconGenerationManifest(
      schemaVersion = IconGenerationManifest.CURRENT_SCHEMA,
      monetUnadaptedIcons = true,
      monetFullBleedIconPadding = true,
    )
    val source = browserSource(
      names = listOf("com.example.authored", "com.example.staticpack", "com.example.fullbleed"),
      paletteNames = setOf("com.example.authored", "com.example.staticpack", "com.example.fullbleed"),
      formats = mapOf(
        "com.example.authored" to IconResourceFormat.PALETTE_MAML,
        "com.example.staticpack" to IconResourceFormat.PALETTE_MAML,
        "com.example.fullbleed" to IconResourceFormat.PALETTE_MAML,
      ),
      generation = generation,
      synthesizedMonetNames = setOf("com.example.staticpack", "com.example.fullbleed"),
      insetMonetNames = setOf("com.example.fullbleed"),
      monetProvenancePresent = true,
    )

    // Authored Monet pack icon: neither synthesized nor inset.
    val authoredProv = resolveAppIconProvenance(
      currentIconBrowserRow(capability("com.example.authored"), source), source,
    )
    assertEquals(IconOriginKind.PACK_REDRAWN, authoredProv.origin)
    assertEquals(false, KeiHomeTriggeredRule.GENERIC_MONET_SYNTHESIS in authoredProv.rules)
    assertEquals(false, KeiHomeTriggeredRule.MONET_FULL_BLEED_INSET in authoredProv.rules)

    // Synthesized non-full-bleed icon: synthesized, NOT inset.
    val staticProv = resolveAppIconProvenance(
      currentIconBrowserRow(capability("com.example.staticpack"), source), source,
    )
    assertTrue(KeiHomeTriggeredRule.GENERIC_MONET_SYNTHESIS in staticProv.rules)
    assertEquals(false, KeiHomeTriggeredRule.MONET_FULL_BLEED_INSET in staticProv.rules)

    // Synthesized full-bleed icon: both synthesized AND inset.
    val fullBleedProv = resolveAppIconProvenance(
      currentIconBrowserRow(capability("com.example.fullbleed"), source), source,
    )
    assertTrue(KeiHomeTriggeredRule.GENERIC_MONET_SYNTHESIS in fullBleedProv.rules)
    assertTrue(KeiHomeTriggeredRule.MONET_FULL_BLEED_INSET in fullBleedProv.rules)
  }

  @Test fun distinguishesShieldedOriginalForkAndRecommendedMappingRuleProvenance() {
    val nnngramPkg = "xyz.nextalone.nnngram"
    val betaPkg = "org.telegram.messenger.beta"
    val source = browserSource(
      names = listOf(nnngramPkg, betaPkg),
      formats = mapOf(
        nnngramPkg to IconResourceFormat.DAY_NIGHT_MAML,
        betaPkg to IconResourceFormat.DAY_NIGHT_MAML,
      ),
      generation = IconGenerationManifest(schemaVersion = IconGenerationManifest.CURRENT_SCHEMA),
    ).copy(
      shieldedOriginalNames = setOf(nnngramPkg),
      shieldedAuthoredNames = setOf(betaPkg),
      mappedRules = mapOf(betaPkg to IconMappingRule.TELEGRAM_CHANNEL),
    )

    val nnngramRow = currentIconBrowserRow(
      capability(nnngramPkg).copy(componentName = "org.telegram.messenger.DefaultIcon"),
      source,
    )
    assertTrue(nnngramRow.shieldedOriginal)
    assertEquals(false, nnngramRow.covered)
    val nnngramProv = resolveAppIconProvenance(nnngramRow, source)
    assertEquals(IconOriginKind.APK_ORIGINAL, nnngramProv.origin)
    assertTrue(KeiHomeTriggeredRule.FOREIGN_CLASS_SHIELD in nnngramProv.rules)
    assertEquals(false, KeiHomeTriggeredRule.RECOMMENDED_MAPPING in nnngramProv.rules)

    val betaRow = currentIconBrowserRow(
      capability(betaPkg).copy(componentName = "org.telegram.messenger.DefaultIcon"),
      source,
    )
    assertTrue(betaRow.covered)
    val betaProv = resolveAppIconProvenance(betaRow, source)
    assertEquals(IconOriginKind.PACK_REDRAWN, betaProv.origin)
    assertEquals(IconMappingRule.TELEGRAM_CHANNEL, betaProv.mappedRule)
    assertTrue(KeiHomeTriggeredRule.RECOMMENDED_MAPPING in betaProv.rules)
    assertTrue(KeiHomeTriggeredRule.FOREIGN_CLASS_SHIELD in betaProv.rules)
  }

  @Test fun provenanceRequiresDynamicPortForColorOsDynamicAndCustomAppliedForCustomSelection() {
    val staticColorOsPkg = "com.tencent.mm"
    val portedDynamicPkg = "com.android.deskclock"
    val pendingCustomPkg = "com.example.pendingcustom"
    val appliedCustomPkg = "com.example.appliedcustom"
    val source = browserSource(
      names = listOf(staticColorOsPkg, portedDynamicPkg, pendingCustomPkg, appliedCustomPkg),
      generation = IconGenerationManifest(
        schemaVersion = IconGenerationManifest.CURRENT_SCHEMA,
        colorOsPackages = setOf(staticColorOsPkg, portedDynamicPkg),
        customIconIdentity = "a".repeat(64),
      ),
    ).copy(
      dynamicPortedNames = setOf(portedDynamicPkg),
      customAppliedNames = setOf(appliedCustomPkg),
      mappingProvenancePresent = true,
    )

    val staticRow = currentIconBrowserRow(capability(staticColorOsPkg), source)
    assertEquals(IconOriginKind.PACK_REDRAWN, resolveAppIconProvenance(staticRow, source).origin)

    val portedRow = currentIconBrowserRow(capability(portedDynamicPkg), source)
    assertEquals(IconOriginKind.COLOR_OS_DYNAMIC, resolveAppIconProvenance(portedRow, source).origin)

    val customSelection = CustomIconSelection(
      packageName = pendingCustomPkg,
      appLabel = "Pending",
      sourceId = "pack",
      sourceTitle = "Pack",
      sourceEntry = pendingCustomPkg,
      token = "t1",
      digest = "0".repeat(64),
      bytes = 128L,
    )
    val pendingRow = currentIconBrowserRow(capability(pendingCustomPkg), source)
    assertEquals(IconOriginKind.PACK_REDRAWN,
      resolveAppIconProvenance(pendingRow, source, customSelection = customSelection).origin)

    val appliedSelection = customSelection.copy(packageName = appliedCustomPkg, appLabel = "Applied")
    val appliedRow = currentIconBrowserRow(capability(appliedCustomPkg), source)
    // A later edit can invalidate the whole local snapshot. Keep the published origin,
    // but never invent a pack title or attribute it to the current local choice.
    val publishedOnly = resolveAppIconProvenance(appliedRow, source)
    assertEquals(IconOriginKind.CUSTOM_ICON, publishedOnly.origin)
    assertNull(publishedOnly.customSelection)
    assertEquals(IconOriginKind.PACK_REDRAWN,
      resolveAppIconProvenance(appliedRow, source.copy(mappingProvenancePresent = false)).origin)
    assertEquals(IconOriginKind.CUSTOM_ICON,
      resolveAppIconProvenance(appliedRow, source, customSelection = appliedSelection).origin)
  }

  @Test fun iconShapeMaskRuleTracksMaskIdentityModeAndShapeConfig() {
    val pkg = "os.demo.pack"
    fun provenance(identity: String, complete: Boolean = true, hasConfig: Boolean = true): AppIconProvenance {
      val source = browserSource(
        names = listOf(pkg),
        generation = IconGenerationManifest(
          schemaVersion = IconGenerationManifest.CURRENT_SCHEMA,
          completeSystemIconConfig = complete,
          iconMaskIdentity = identity,
        ),
      ).copy(hasShapeMaskConfig = hasConfig)
      return resolveAppIconProvenance(currentIconBrowserRow(capability(pkg), source), source)
    }

    val offProvenance = provenance("original", complete = true, hasConfig = true)
    assertFalse(KeiHomeTriggeredRule.ICON_SHAPE_MASK in offProvenance.rules)
    assertNull(offProvenance.maskIdentity)

    val forceProvenance = provenance(IconMaskPolicy.FORCE_HYPER_OS4_IDENTITY, complete = true, hasConfig = true)
    assertTrue(KeiHomeTriggeredRule.ICON_SHAPE_MASK in forceProvenance.rules)
    assertEquals(IconMaskPolicy.FORCE_HYPER_OS4_IDENTITY, forceProvenance.maskIdentity)

    val missingConfigProvenance = provenance(IconMaskPolicy.FORCE_HYPER_OS4_IDENTITY, complete = true, hasConfig = false)
    assertFalse(KeiHomeTriggeredRule.ICON_SHAPE_MASK in missingConfigProvenance.rules)
    assertNull(missingConfigProvenance.maskIdentity)
  }
}
