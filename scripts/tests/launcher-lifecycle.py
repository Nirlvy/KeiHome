#!/usr/bin/env python3
"""Offline Home 1029 lifecycle audit. Debug symbols are never consumed by runtime hooks."""
import argparse
import hashlib
import json
from pathlib import Path
import struct
import sys

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).parent / "icon-highlight"))
from elf_fixture import Image

ROLES = {
    "IconPackageRefresher.refreshPackageIcons": [
        "IconPackageRefresher._clearPackageIconCacheV1", "IconCacheV2.evict",
        "IconCacheV2.evictDesktopMonochrome", "ShortcutInfoModel.setDrawableHandle",
        "ListNotifierMixin._notifyIdUpdate"],
    "HotseatThemeBackground.startListening": ["WidgetsBinding.removeObserver", "List._growToNextCapacity"],
    "HotseatThemeBackground.didChangePlatformBrightness": ["HotseatThemeBackground.update"],
    "HotseatThemeBackground.dispose": ["WidgetsBinding.removeObserver", "RxObjectMixin.value",
                                       "RxObjectMixin.value=", "Image.dispose"],
    "ThemeResourcesSystem._seedInitialNightMode": ["ThemeChangeSignals.readInitialNightMode"],
    "ThemeChangeSignals.readInitialNightMode": ["ThemeChangeSignals._readCurrentUiMode"],
    "ThemeChangeSignals.handleConfigEvent": ["ThemeResourcesSystem.getSystem", "ThemeResourcesSystem.poke",
                                              "ThemeResourcesSystem.applyNightMode", "ThemeResourcesSystem.applyDensityChange",
                                              "ThemeResourcesSystem.applyFontScaleChange"],
    "ThemeResourcesSystem.applyNightMode": ["ThemeResourcesSystem.setNightModeEnable",
                                             "ThemeResourcesSystem._clearRenderCaches", "ThemeChangeNotifier.notifyThemeChanged"],
    "ThemeResourcesSystem.setNightModeEnable": ["ThemeResources.setNightModeEnable", "_LinkedHashMapMixin.clear"],
    "ThemeResourcesSystem.getResBitmap": ["ThemeResourcesSystem.isThemeEnabled", "ThemeResourcesSystem._ensureIconInited",
                                           "ThemeResources.isHomePackage", "ThemeResources.getIconBitmap"],
    "ThemeResources.getIconBitmap": ["ThemeResources._getIconBitmapLocal"],
    "ThemeResources._getIconBitmapLocal": ["DensityUtils.getDensityFallbackOrder", "DensityUtils.getSmallestScreenWidthDp",
                                            "ThemePackage._withRenameFallback", "ThemePackage.getFile", "ThemePackage.getFileExact"],
    "HotseatThemeBackground.update": [
        "_loadBytes", "HotseatThemeBackgroundData.parse", "Image.dispose", "RxObjectMixin.value=",
        "HotseatThemeBackground._disposeAfterFrame"],
    "_loadBytes": ["ThemeResourcesSystem._seedInitialNightMode", "ThemeChangeSignals._subscribeConfigStream",
                   "ThemeResourcesSystem.getResBitmap"],
    "HotseatThemeBackgroundData.parse": [
        "decodeNinePatchChunk", "HotseatThemeBackgroundData._sliceFromChunk", "Image.dispose"],
    "HotseatThemeBackgroundData._sliceFromChunk": ["NinePatchChunk.isDegenerate", "List.last"],
    "HotseatThemeBackgroundWidget._buildAligned": ["OffsetBase.isFinite", "HotseatThemeBackgroundWidget._buildImage"],
    "HotseatThemeBackgroundWidget._buildImage": ["OffsetBase.isFinite", "DeviceConfig.systemDensity"],
    "ViewWidgetConverter.releaseRemoteComposeForTeardown": [
        "ViewWidgetConverter.clearRemoteComposeStateUpdater", "ViewWidgetConverter.clearRcClickResponses"],
    "_RemoteComposePlayerViewState.didUpdateWidget": [
        "ChangeNotifier.removeListener", "ChangeNotifier.addListener", "List.clear",
        "_RemoteComposePlayerViewState._onContent"],
    "_RemoteComposePlayerViewState.dispose": ["ChangeNotifier.removeListener"],
    "_RemoteComposePlayerViewState._scheduleNextFrame": ["List._growToNextCapacity"],
    "HotseatThemeBackground._disposeAfterFrame": ["SchedulerBinding.endOfFrame", "Future.then"],
    "RemoteComposeFrameDriver.clampNextFrame": ["RemoteComposeFrameDriver._defaultFps"],
    "ViewWidgetConverter._applySetDrawInstruction": [
        "SetDrawInstructionActionDataImpl.getDrawInstruction", "DrawInstructionsImpl.getInstructions",
        "RemoteComposeParser.parse", "isRemoteComposeDocRenderable", "resolveRemoteComposeRenderDecision"],
    "RemoteComposeParser.parse": ["RemoteComposeParser._maybeDecompress", "RemoteComposeParser._tryParse"],
    "RemoteComposeParser._tryParse": ["_Reader.parseDocument"],
    "_Reader.parseDocument": ["WireReader.readByte", "RemoteComposeHeader.read", "_Reader._handleOp"],
    "RemoteComposeHeader.read": ["WireReader.readInt", "WireReader.readLong"],
    "isRemoteComposeDocRenderable": ["RemoteComposeDocument.canBeDisplayed", "RemoteComposeDocument.isEmpty"],
    "resolveRemoteComposeRenderDecision": ["RemoteComposeParser.isPrefixRomBlobShift"],
    "RemoteComposeParser.isPrefixRomBlobShift": ["RemoteComposeParser._be32"],
    "RemoteComposeState.getOpsToUpdate": ["RemoteComposeState.hasListener", "javaToInt"],
    "IconTitleColorController._reload": ["ThemeResourcesSystem.getColor", "ValueNotifier.value="],
    "FolderIconWidget._folderTitleTextStyle": ["GridConfig.getTitleTextSize"],
    "_RemoteComposeViewState._maybeStartTicker": [
        "RemoteComposeDocument.animates", "RemoteComposeDocument.hasParticleSystem",
        "_RemoteComposeViewState._hasMarquee", "Ticker.start", "_WidgetTicker.dispose", "_Timer.cancel"],
    "FolderClingGetxController.titleExitEditingMode": [
        "FolderInfoModel.markTitleEditedByUser", "FolderClingGetxController.setTitle"],
    "FolderClingGetxController.setTitle": ["FolderInfoModel.setTitle"],
    "FolderHelper._updateFolderTitleAsync": [
        "FolderInfoModel.clearTitleEditedByUser", "FolderInfoModel.updateFolderTitle", "Future.then"],
    "MamlVisibilitySignals._applyOverView": ["MamlVisibilitySignals._updateGlobalPaused"],
    "MamlVisibilitySignals._updateGlobalPaused": [
        "MamlRefreshScheduler.setSuspended", "MamlVisibilitySignals._pauseAllResumed",
        "MamlVisibilitySignals._resumeCandidates"],
    "MamlVisibilitySignals._pauseAllResumed": ["MamlLifecycleGuard.pause"],
    "MamlWidgetGetxController.executePause": ["MamlLifecycleGuard.pause"],
    "_RemoteComposeViewState._refresh": ["ValueNotifier.value=", "_RemoteComposeViewState._ensureTicking"],
    "_RemoteComposeViewState.didUpdateWidget": [
        "_RemoteComposeViewState._ensureTicking", "RemoteComposeDocument.canBeDisplayed",
        "RemoteComposeDocument.applyUpdate", "RemoteComposeBitmapCache.evict",
        "_RemoteComposeViewState._submitBitmaps", "_RemoteComposeViewState._submitFonts",
        "_RemoteComposeViewState._maybeStartTicker", "RemoteComposeState.disposePersistentOffscreen"],
    "FolderInfoModel.markTitleEditedByUser": ["_LinkedHashSetMixin.add"],
    "FolderInfoModel.clearTitleEditedByUser": ["_LinkedHashSetMixin.remove"],
    "FolderInfoModel.isTitleEditedByUser": ["_LinkedHashSetMixin.contains"],
    "FolderHelper._applyDefaultFolderTitle": ["FolderInfoModel.isTitleEditedByUser", "FolderInfoModel.setTitle"],
    "FolderInfoModel.setTitle": ["FolderInfoModel.updateFolderInDatabase"],
    "FolderSheetGetXController._renameFolder": ["FolderInfoModel.setTitle"],
    "RecentsStatusBarController.armReleaseFallback": ["RecentsStatusBarController._owns", "_Timer.cancel"],
    "RecentsStatusBarController._cancelReleaseFallback": ["_Timer.cancel"],
    "RecentsStatusBarController.show": ["RecentsStatusBarController._owns", "StatusBarController.hideStatusBarContent"],
    "MamlWidgetGetxController.executeResume": ["MamlLifecycleGuard.resume"],
    "MamlWidgetGetxController.onClose": ["_Timer.cancel", "Ticker.stop", "Ticker.dispose",
                                       "MamlRefreshScheduler.cancel"],
    "_RemoteComposeViewState._ensureTicking": ["_Timer.cancel", "TickerProviderStateMixin.createTicker", "Ticker.start"],
    "TickerProviderStateMixin.createTicker": ["TickerProviderStateMixin._updateTickerModeNotifier", "Ticker.muted="],
    "TickerProviderStateMixin._updateTickerModeNotifier": ["TickerMode.getNotifier"],
    "TickerMode.getNotifier": ["Element.getInheritedWidgetOfExactType"],
    "Ticker.muted=": ["Ticker.unscheduleTick", "Ticker.shouldScheduleTick", "Ticker.scheduleTick"],
    "Ticker.unscheduleTick": ["SchedulerBinding.cancelFrameCallbackWithId"],
    "_RemoteComposeViewState._onTick": ["RemoteComposeSystemVariables.setAnimationClock",
                                       "_RemoteComposeViewState._refreshSystemTime",
                                       "RemoteComposeTouchExpression.apply",
                                       "_RemoteComposeViewState._advanceParticles",
                                       "RemoteComposeState.getOpsToUpdate", "_RemoteComposeViewState._advanceEdgeEffects",
                                       "RemoteComposeState.takeParticlesNeedRepaint", "_RemoteComposeViewState._anyRippleActive",
                                       "_RemoteComposeViewState._anyMarqueeActive",
                                       "RemoteComposeFrameDriver.clampNextFrame", "Ticker.stop", "_Timer.cancel"],
    "_RemoteComposeViewState.dispose": ["_WidgetTicker.dispose", "RemoteComposeBitmapCache.dispose",
                                       "RemoteComposeState.disposePersistentOffscreen"],
}
for method in ("hideTentative", "confirmHidden", "cancelTentative", "releaseOnBackground"):
    ROLES["RecentsStatusBarController." + method] = ["RecentsStatusBarController._cancelReleaseFallback"]


def call_target(image, pc):
    word, = struct.unpack_from("<I", image.mapped, pc)
    if word >> 26 == 37:
        return pc + (((word & 0x3ffffff) ^ 0x2000000) - 0x2000000) * 4


def inspect(image):
    result = {}
    # The VM emits many mixin specializations. Only follow the one called by this view.
    callers = {"TickerProviderStateMixin.createTicker": "_RemoteComposeViewState._ensureTicking",
               "TickerProviderStateMixin._updateTickerModeNotifier": "TickerProviderStateMixin.createTicker"}
    for owner, required in ROLES.items():
        matches = []
        if owner in callers:
            site, = result[callers[owner]][1][owner]
            bound = call_target(image, site)
        for start, size in image.syms.get(owner, ()):
            if owner in callers and start != bound:
                continue
            calls = [(pc, call_target(image, pc)) for pc in range(start, start + size - 3, 4)]
            edges = {}
            for callee in required:
                targets = {address for address, _ in image.syms.get(callee, ())}
                edges[callee] = [pc for pc, target in calls if target in targets]
            if all(edges.values()):
                matches.append((start, edges))
        if len(matches) != 1:
            raise ValueError(f"{owner}: expected one linked implementation, got {len(matches)}")
        result[owner] = matches[0]

    for owner in ("FolderClingGetxController.titleExitEditingMode", "FolderHelper._updateFolderTitleAsync",
                  "_RemoteComposePlayerViewState.didUpdateWidget", "HotseatThemeBackground.update",
                  "ViewWidgetConverter.releaseRemoteComposeForTeardown", "_RemoteComposeViewState.didUpdateWidget",
                  "ViewWidgetConverter._applySetDrawInstruction", "RemoteComposeParser.parse",
                  "_Reader.parseDocument", "HotseatThemeBackground._disposeAfterFrame",
                  "HotseatThemeBackground.startListening", "HotseatThemeBackground.dispose", "_loadBytes",
                  "ThemeChangeSignals.handleConfigEvent", "ThemeResourcesSystem.applyNightMode",
                  "ThemeResourcesSystem.setNightModeEnable", "ThemeResourcesSystem.getResBitmap",
                  "ThemeResources._getIconBitmapLocal"):
        first_calls = [min(sites) for sites in result[owner][1].values()]
        if first_calls != sorted(first_calls):
            raise ValueError(f"{owner}: call order changed")

    slots = set()
    for action in ("mark", "clear", "is"):
        start, _ = result["FolderInfoModel." + action + "TitleEditedByUser"]
        base, load = struct.unpack_from("<II", image.mapped, start + 16)
        if base != 0xf9403f40 or load & 0xffc003ff != 0xf9400000:
            raise ValueError("unknown edited-title store")
        slots.add((load >> 10 & 4095) * 8)
    if len(slots) != 1:
        raise ValueError("inconsistent edited-title store")
    _, edges = result["FolderHelper._applyDefaultFolderTitle"]
    check, = edges["FolderInfoModel.isTitleEditedByUser"]
    write = min(edges["FolderInfoModel.setTitle"])
    branch, *ret = struct.unpack_from("<5I", image.mapped, check + 4)
    skip = check + 4 + ((branch >> 5) & 0x3fff) * 4
    if (branch & 0xfff8001f != 0x37200000 or ret[-1] != 0xd65f03c0
            or not check + 20 < skip < write):
        raise ValueError("edited title no longer returns before default naming")
    return {"sha256": hashlib.sha256(image.data).hexdigest(), "edited_slot": slots.pop(), "roles": result}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("library", type=Path)
    parser.add_argument("--negative", action="store_true", help="exercise rejection paths on an in-memory copy")
    parser.add_argument("--branches", action="store_true", help="execute selected 1029 branches with Unicorn")
    parser.add_argument("--dock-png", type=Path, action="append", default=[],
                        help="also check a compiled hotseat_background.9.png (repeat for each density or mode)")
    parser.add_argument("--dock-mtz", type=Path, action="append", default=[],
                        help="check compiled day/night hotseat images in the com.miui.home archive")
    parser.add_argument("--remote-samples", type=Path,
                        help="JSON from RemoteComposeSamples.java, alongside the AndroidX .rc files")
    args = parser.parse_args()
    if (args.dock_png or args.dock_mtz or args.remote_samples) and not args.branches:
        parser.error("External fixtures require --branches")
    image = Image(args.library)
    report = inspect(image)
    if args.negative:
        for owner, offset in (("RemoteComposeFrameDriver.clampNextFrame", None),
                              ("RemoteComposeState.getOpsToUpdate", None),
                              ("_RemoteComposeViewState._onTick", None),
                              ("TickerProviderStateMixin.createTicker", None),
                              ("TickerProviderStateMixin._updateTickerModeNotifier", None),
                              ("TickerMode.getNotifier", None),
                              ("Ticker.muted=", None),
                              ("Ticker.unscheduleTick", None),
                              ("ViewWidgetConverter._applySetDrawInstruction", None),
                              ("RemoteComposeParser.parse", None),
                              ("RemoteComposeParser._tryParse", None),
                              ("_Reader.parseDocument", None),
                              ("RemoteComposeHeader.read", None),
                              ("isRemoteComposeDocRenderable", None),
                              ("resolveRemoteComposeRenderDecision", None),
                              ("RemoteComposeParser.isPrefixRomBlobShift", None),
                              ("IconPackageRefresher.refreshPackageIcons", None),
                              ("HotseatThemeBackground.startListening", None),
                              ("HotseatThemeBackground.didChangePlatformBrightness", None),
                              ("HotseatThemeBackground.dispose", None),
                              ("ThemeResourcesSystem._seedInitialNightMode", None),
                              ("ThemeChangeSignals.readInitialNightMode", None),
                              ("ThemeChangeSignals.handleConfigEvent", None),
                              ("ThemeResourcesSystem.applyNightMode", None),
                              ("ThemeResourcesSystem.setNightModeEnable", None),
                              ("ThemeResourcesSystem.getResBitmap", None),
                              ("ThemeResources.getIconBitmap", None),
                              ("ThemeResources._getIconBitmapLocal", None),
                              ("_loadBytes", None),
                              ("HotseatThemeBackgroundData.parse", None),
                              ("HotseatThemeBackground._disposeAfterFrame", None),
                              ("HotseatThemeBackgroundData._sliceFromChunk", None),
                              ("HotseatThemeBackgroundWidget._buildAligned", None),
                              ("HotseatThemeBackgroundWidget._buildImage", None),
                              ("_RemoteComposePlayerViewState.didUpdateWidget", None),
                              ("_RemoteComposePlayerViewState.dispose", None),
                              ("ViewWidgetConverter.releaseRemoteComposeForTeardown", None),
                              ("_RemoteComposeViewState.didUpdateWidget", None),
                              ("_RemoteComposePlayerViewState._scheduleNextFrame", None),
                              ("IconTitleColorController._reload", None),
                              ("FolderIconWidget._folderTitleTextStyle", None),
                              ("_RemoteComposeViewState._maybeStartTicker", None),
                              ("FolderInfoModel.markTitleEditedByUser", 20),
                              ("FolderHelper._applyDefaultFolderTitle", 28),
                              ("RecentsStatusBarController._cancelReleaseFallback", None),
                              ("MamlWidgetGetxController.onClose", None),
                              ("_RemoteComposeViewState.dispose", None)):
            start, edges = report["roles"][owner]
            # Some close paths cancel several timers. Remove every call proving one required edge.
            sites = [start + offset] if offset else next(iter(edges.values()))
            original = {pc: image.mapped[pc:pc + 4] for pc in sites}
            try:
                for pc in sites:
                    struct.pack_into("<I", image.mapped, pc, 0xd503201f)
                inspect(image)
            except ValueError:
                print("Rejected", owner, file=sys.stderr)
            else:
                raise AssertionError(owner)
            finally:
                for pc, word in original.items():
                    image.mapped[pc:pc + 4] = word
    if args.branches:
        from launcher_lifecycle_arm64 import exercise
        from launcher_dock_fixture import read_patches
        report["branches"] = exercise(image, report, read_patches(args.dock_png, args.dock_mtz), args.remote_samples)
    print(json.dumps(report, indent=2))
