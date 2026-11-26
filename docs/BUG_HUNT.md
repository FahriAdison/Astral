# Astral End-to-End Bug Hunt Report (M5)

Audit scope: Kotlin source under `app/src/main/java/com/fahriadison/astral/`, `build.gradle.kts`, and `AndroidManifest.xml`. All entries were verified directly against repository files.

| ID | Category | Severity | Target File(s) |
| :--- | :--- | :--- | :--- |
| BUG-01 | Permission | High | `MainActivity.kt`, `AstralViewModel.kt`, `UserPreferencesRepository.kt` |
| BUG-02 | Permission | Medium | `SettingsScreen.kt`, `AstralNavHost.kt` |
| BUG-03 | Permission | Medium | `MainActivity.kt`, `SettingsScreen.kt`, `AstralViewModel.kt` |
| BUG-04 | Permission | Medium | `LocalMediaScanner.kt`, `AstralViewModel.kt` |
| BUG-05 | Scanner | High | `LocalMediaScanner.kt` |
| BUG-06 | Scanner | Medium | `LocalMediaScanner.kt`, `TrackDao.kt` |
| BUG-07 | Scanner | Medium | `LocalMediaScanner.kt` |
| BUG-08 | Scanner | Low | `LocalMediaScanner.kt` |
| BUG-09 | Scanner | Medium | `UserPreferencesRepository.kt`, `AudioFileFilter.kt` |
| BUG-10 | Scanner | Medium | `FolderIndexer.kt`, `FoldersScreen.kt` |
| BUG-11 | Scanner | Low | `LocalLyricsLoader.kt` |
| BUG-12 | Scanner | High | `PlaybackManager.kt`, `QueueOrderEngine.kt` |
| BUG-13 | Playback | Critical | `PlaybackManager.kt`, `AstralPlaybackService.kt` |
| BUG-14 | Playback | Critical | `AstralPlaybackService.kt` |
| BUG-15 | Playback | Medium | `AstralPlaybackService.kt`, `PlaybackManager.kt` |
| BUG-16 | Playback | High | `PlaybackManager.kt`, `QueueOrderEngine.kt`, `AstralViewModel.kt` |
| BUG-17 | Playback | Medium | `PlaybackManager.kt` |
| BUG-18 | Playback | Medium | `PlaybackManager.kt` |
| BUG-19 | Playback | Critical | `AudioSpecExtractor.kt` |
| BUG-20 | Playback | Medium | `PlaybackManager.kt` |
| BUG-21 | Playback | High | `WaveformExtractor.kt` |
| BUG-22 | Playback | Low | `LrcParser.kt` |
| BUG-23 | Persistence | High | `UserPreferencesRepository.kt` |
| BUG-24 | Persistence | High | `AstralPlaybackService.kt`, `PlaybackManager.kt`, `UserPreferencesRepository.kt` |
| BUG-25 | Persistence | Medium | `LibraryRepository.kt` |
| BUG-26 | Persistence | Low | `UserPreferencesRepository.kt` |
| BUG-27 | UI / Layout | High | `AstralStateViews.kt`, `SearchScreen.kt` |
| BUG-28 | UI / Layout | Medium | `AstralNavHost.kt`, `TrackRow.kt`, `SearchScreen.kt`, `LibraryScreen.kt` |
| BUG-29 | UI / Nav | Medium | `AstralNavHost.kt`, `LibraryScreen.kt`, `PlaylistsScreen.kt` |
| BUG-30 | UI / State | Medium | Feature screens + sheets (`rememberSaveable` migration) |
| BUG-31 | UI / Gesture | High | `QueueSheet.kt` |
| BUG-32 | UI / Gesture | Medium | `HairlineWaveform.kt`, `NowPlayingSheet.kt` |
| BUG-33 | UI / Nav | Low | `AstralNavHost.kt` |
| BUG-34 | 4GB Perf | Critical | `AstralViewModel.kt` |
| BUG-35 | Crash/Race | Medium | `QueueSheet.kt`, `QueueOrderEngine.kt`, `PlaybackManager.kt`, `AstralViewModel.kt` |
| BUG-36 | State/Scan | Low | `AstralViewModel.kt` |
| BUG-37 | 4GB Perf | Medium | `HomeScreen.kt`, `AstralViewModel.kt` |

---

## 1. Permission Flow

### BUG-01: Premature permanent-denial state and lost flag across restarts
- **Files:** `MainActivity.kt`, `AstralViewModel.kt`, `UserPreferences.kt`, `UserPreferencesRepository.kt`
- **Symptom:** Denying audio permission once skips the second system prompt opportunity and locks into the App Settings prompt; conversely, restarting after a genuine permanent denial resets back to the broken in-app request CTA.
- **Root Cause:** `permissionRequestedOnce` is stored only in memory in `AstralViewModel` without persistence and without inspecting `ActivityCompat.shouldShowRequestPermissionRationale`.
- **Fix:** Persist `hasRequestedAudioPermission` in `UserPreferencesRepository` and evaluate permanence dynamically via `hasRequestedAudioPermission && !granted && !ActivityCompat.shouldShowRequestPermissionRationale(...)` on both permission result and `ON_RESUME`.

### BUG-02: Settings permission button becomes a dead action when permanently denied
- **Files:** `SettingsScreen.kt`, `AstralNavHost.kt`
- **Symptom:** Tapping `"Izinkan Akses Audio"` inside Settings after permanent denial does nothing.
- **Root Cause:** `SettingsScreen` lacked `onOpenAppSettings` and `permanentlyDenied` awareness.
- **Fix:** Pass `isAudioPermissionPermanentlyDenied` and `onOpenAppSettings`, updating label/handler to `"Buka Pengaturan"` when permanently denied.

### BUG-03: Android 13+ `POST_NOTIFICATIONS` state ignored with no recovery path
- **Files:** `MainActivity.kt`, `AstralViewModel.kt`, `SettingsScreen.kt`
- **Symptom:** Denying notification permission silently hides media notifications and lockscreen controls without feedback or a way to grant it later.
- **Root Cause:** Permission launcher only tracked audio grant and exposed no notification grant status or recovery trigger in Settings.
- **Fix:** Track `hasNotificationPermission` across resume/results (`SDK_INT < 33` treated granted) and show a notification permission banner/CTA in `SettingsScreen`.

### BUG-04: Mid-scan `SecurityException` leaves UI thinking permission is granted
- **Files:** `LocalMediaScanner.kt`, `AstralViewModel.kt`
- **Symptom:** Revoking storage access mid-scan shows a raw error screen instead of the permission prompt.
- **Root Cause:** `resolver.query` did not handle `SecurityException` explicitly, and `rescanLibrary()` error recovery did not re-check `hasAudioPermission()`.
- **Fix:** Re-check permission in `scanAndSync` / `rescanLibrary()` `catch` blocks and reset `scanError` when access is absent.

---

## 2. Scanner & Library Indexing

### BUG-05: 0-byte / corrupted files indexed when minimum duration is 0 ("Semua")
- **File:** `LocalMediaScanner.kt`
- **Symptom:** Setting min duration to 0 indexes empty 0-byte audio files that fail on playback.
- **Root Cause:** `meetsDurationFilter(0L, 0)` evaluates true and `sizeBytes <= 0L` was not checked before `scannedIds.add`.
- **Fix:** Skip rows with `sizeBytes <= 0L` prior to recording `scannedIds`.

### BUG-06: Incremental rescan erases extracted `AudioSpec` and misses tag-only edits
- **Files:** `LocalMediaScanner.kt`, `TrackDao.kt`
- **Symptom:** Changing folder paths drops cached `bitDepth`/`sampleRateHz`/`channelCount`; editing tags in place without changing file size/mtime fails to update title/artist/album.
- **Root Cause:** `TrackSignature` omitted tag fields and spec columns, and `toUpsert` hardcoded `bitDepth = null`, `sampleRateHz = null`, `channelCount = null`.
- **Fix:** Include title, artist, album, albumId, trackNumber, and spec columns in `TrackSignature`, carrying existing specs forward when `sizeBytes` and `dateModifiedSec` match.

### BUG-07: `.nomedia` check skips ancestor folders
- **File:** `LocalMediaScanner.kt`
- **Symptom:** Audio files in nested subfolders beneath a parent `.nomedia` directory still get indexed.
- **Root Cause:** `hasNoMediaMarker` only tested `File(folderPath, ".nomedia")`.
- **Fix:** Walk parent directories upward with memoization in `noMediaCache`.

### BUG-08: Multi-disc `trackNumber % 1000` flattens album track ordering
- **File:** `LocalMediaScanner.kt`
- **Symptom:** Multi-disc `TRACK` values (`1001`, `2001`) interleave as track `1, 1, 2, 2`.
- **Root Cause:** `% 1000` discarded the disc digit prior to persisting `TrackEntity.trackNumber`.
- **Fix:** Persist `cursor.getInt(trackIdx).coerceAtLeast(0)` so album grouping keeps disc order intact.

### BUG-09: Folder whitelist/blacklist case-sensitivity and backslash mismatch
- **Files:** `AudioFileFilter.kt`, `UserPreferencesRepository.kt`
- **Symptom:** Differently cased folder rules or trailing slashes fail to match or fail to remove.
- **Root Cause:** Custom trim logic diverged from `AudioFileFilter.normalizePath` and prefix matching was case-sensitive.
- **Fix:** Normalize with `AudioFileFilter.normalizePath` on add/remove and match folder paths case-insensitively (`ignoreCase = true`).

### BUG-10: Root `"/"` tracks dropped in `FolderIndexer` & stale `activeFolderPath` on `"Ringkas"` toggle
- **Files:** `FolderIndexer.kt`, `FoldersScreen.kt`
- **Symptom:** Tracks resolved to `"/"` disappear from Folders view; toggling collapsed folders leaves `activeFolderPath` pointing at a removed intermediate path.
- **Root Cause:** Empty segment lists returned early via `segments.size <= rootPrefixSegments.size`; `FoldersScreen` never reconciled `activeFolderPath` when `activeNode == null`.
- **Fix:** Emit an explicit `"Root"` node for `"/"` tracks and reset `activeFolderPath = null` in `LaunchedEffect` when missing from tree.

### BUG-11: Sidecar `.lrc` lookup uses directory prefix matching
- **File:** `LocalLyricsLoader.kt`
- **Symptom:** `/Music` can load a matching `.lrc` from `/Music2/song.lrc`.
- **Root Cause:** Checked `path.startsWith(folderPath)` instead of exact parent equality.
- **Fix:** Normalize and compare `path.substringBeforeLast('/', "")` with `folderPath`.

### BUG-12: Tracks deleted during rescan remain in active playback queue
- **Files:** `PlaybackManager.kt`, `QueueOrderEngine.kt`
- **Symptom:** Deleted files stay visible in MiniPlayer/Continue Listening and throw errors when played.
- **Root Cause:** `observeLibraryTrackUpdates` skipped empty emission and never pruned missing track IDs from `QueueOrderEngine`.
- **Fix:** Add `reconcileWithLibrary(tracksById)` to prune deleted track IDs cleanly and sync/clear `MediaController`.

---

## 3. Playback Engine & Lifecycle

### BUG-13: Dead `MediaController` cached forever after `AstralPlaybackService` stops
- **Files:** `PlaybackManager.kt`, `AstralPlaybackService.kt`
- **Symptom:** Pausing and swiping the app from Recents stops the service, after which Play/Skip silently fail until process kill.
- **Root Cause:** `awaitController()` never nulled `controllerDeferred` on success, returning the dead completed `MediaController` whenever `!controller.isConnected`, and tickers/state never reset on disconnect.
- **Fix:** Clear `controllerDeferred = null` in `finally`, discard disconnected controllers, register `MediaController.Listener.onDisconnected`, check `isConnected` in `positionTickerJob`, and reset `isPlaying = false` on disconnect.

### BUG-14: Toggling OFF "Gapless playback" halts playback after every track
- **File:** `AstralPlaybackService.kt`
- **Symptom:** Turning off Gapless playback pauses ExoPlayer at the end of every song instead of advancing to the next queue track.
- **Root Cause:** Assigned `player.pauseAtEndOfMediaItems = !prefs.gaplessPlayback`, misunderstanding ExoPlayer's `pauseAtEndOfMediaItems` API.
- **Fix:** Keep `player.pauseAtEndOfMediaItems = false` continuously.

### BUG-15: External `MediaSession` controllers never receive shuffle state updates
- **Files:** `AstralPlaybackService.kt`, `PlaybackManager.kt`
- **Symptom:** Lockscreen / Bluetooth / Media notification shuffle state stays stale while ExoPlayer shuffle toggles are avoided to prevent double shuffling.
- **Root Cause:** `sessionPlayer` returned `playbackManager.isShuffled()` dynamically without emitting `Player.Listener.onShuffleModeEnabledChanged` to attached session listeners.
- **Fix:** Track listeners registered via `ForwardingPlayer` (`sessionPlayer`) and notify them via `Player.Events` whenever `PlaybackManager` updates shuffle mode.

### BUG-16: Unsynchronized `PlaybackManager` coroutines & `playQueueItemAt` out-of-bounds crash
- **Files:** `PlaybackManager.kt`, `QueueOrderEngine.kt`, `AstralViewModel.kt`
- **Symptom:** Tapping a queue item during concurrent removal/clear can crash Media3 with `IllegalSeekPositionException`; rapid queue calls while `awaitController()` suspends race out of order.
- **Root Cause:** `QueueOrderEngine.setCurrentIndex` silently ignored invalid indices without signaling, `playQueueItemAt` passed raw `index`, and `PlaybackManager` lacked a mutation `Mutex`.
- **Fix:** Serialize queue/controller mutations in `PlaybackManager` with `Mutex`, re-validate against the post-await snapshot in `playQueueItemAt`, validate bounds before `setMediaItems`/`seekTo`, and integrate optional `shuffle = true` atomically in `playTracks`.

### BUG-17: Skipping while paused or replaying active track drops Play History
- **File:** `PlaybackManager.kt`
- **Symptom:** Skipping tracks from pause or replaying the current track after `STATE_ENDED`/`RepeatMode.ONE` does not record play counts or Recently Played.
- **Root Cause:** `onMediaItemTransition` checked `mc.playWhenReady` before `mc.play()` executed, and `lastRecordedTrackId` was never cleared on `STATE_ENDED`, repeat transitions, or explicit `playTracks`.
- **Fix:** Record active track play in `onIsPlayingChanged(true)`, and reset `lastRecordedTrackId` on `STATE_ENDED`, `MEDIA_ITEM_TRANSITION_REASON_REPEAT`, and `playTracks`.

### BUG-18: Duplicate track IDs confuse active-item sync and transitions
- **File:** `PlaybackManager.kt`
- **Symptom:** Queuing the same song twice causes wrong active index reconciliation when toggling shuffle or transitioning.
- **Root Cause:** Compared only `mediaId` (`track.id`) even though `toMediaItem` already embedded `entry.entryId` inside `mediaMetadata.extras`.
- **Fix:** Match `mediaItem?.mediaMetadata?.extras?.getString("entryId") == entry.entryId` with `mediaId` fallback.

### BUG-19: `AudioSpecExtractor.parseWavFormatHeader` integer overflow crash
- **File:** `AudioSpecExtractor.kt`
- **Symptom:** Malformed WAV files with large unsigned chunk headers overflow `Int` offset negative and throw `ArrayIndexOutOfBoundsException`.
- **Root Cause:** Signed `Int` addition `chunkSize + (chunkSize and 1) + 8` wraps negative while passing `offset + 8 <= bytes.size`.
- **Fix:** Compute chunk advancement in `Long`, break on invalid bounds, and wrap `parseWavFormatHeader` in bounds guards.

### BUG-20: Continue Listening position leaks across deleted track & empty resumption returns `index = 0`
- **File:** `PlaybackManager.kt`
- **Symptom:** If saved track was deleted, next track resumes mid-song using the deleted track's timestamp; empty resumption returns `startIndex = 0` rather than `C.INDEX_UNSET`.
- **Root Cause:** Missing track fallback kept `lastPositionMs` instead of resetting `0L`; `buildPlaybackResumptionItems` lacked empty queue handling and duration clamping.
- **Fix:** Reset restored position to `0L` when `savedTrackId` is missing from `activeTracks`, clamp `startPos`, and return `C.INDEX_UNSET`/`C.TIME_UNSET` on empty queue.

### BUG-21: `WaveformExtractor` buffer limit order, 24/32-bit PCM, `NaN` cache risk, and prime retry cap
- **File:** `WaveformExtractor.kt`
- **Symptom:** Buffer `position(offset)` before `limit(limit)` risks `IllegalArgumentException`; 24/32-bit PCM misdecodes as 16-bit shorts; corrupted cache floats produce `NaN` in `Canvas`; sparse seek priming drops frames after 12 tries.
- **Root Cause:** Wrong `ByteBuffer` limit order, missing `ENCODING_PCM_24BIT_PACKED`/`ENCODING_PCM_32BIT` branches, missing `isFinite()`/file size guard, low retry threshold.
- **Fix:** Call `clear()`, `limit(...)`, then `position(...)`; add 24/32-bit signed LE PCM decoding; sanitize non-finite floats and bound `.wavef` file reads; raise decode attempt cap to `48`.

### BUG-22: `LrcParser` ignores `[offset:...]` after UTF-8 BOM
- **File:** `LrcParser.kt`
- **Symptom:** First-line `[offset:+500]` fails to match on UTF-8 BOM files.
- **Root Cause:** Leading `\uFEFF` remained intact on line 1.
- **Fix:** Strip leading `\uFEFF` before splitting lines.

---

## 4. Persistence

### BUG-23: Unhandled DataStore `CorruptionException` on writes
- **File:** `UserPreferencesRepository.kt`
- **Symptom:** Corrupted `.preferences_pb` crashes on first preference write.
- **Root Cause:** `preferencesDataStore` omitted `corruptionHandler`.
- **Fix:** Add `ReplaceFileCorruptionHandler { emptyPreferences() }`.

### BUG-24: Async service session flush loses position on force stop / races queue clears
- **Files:** `AstralPlaybackService.kt`, `PlaybackManager.kt`, `UserPreferencesRepository.kt`
- **Symptom:** Swiping away paused playback drops recent seek position before DataStore commit finishes; concurrent saves overwrite `clearPlaybackSession`.
- **Root Cause:** `flushSessionFromService` launched an unawaited `ioScope.launch` right before `stopSelf`/`onDestroy`, without serializing save/clear writes.
- **Fix:** Serialize save/clear through a `Mutex` in `PlaybackManager`, cache `rememberLastQueue` in memory to eliminate extra `.first()` reads, and perform bounded synchronous flush (`withTimeoutOrNull`) inside `runBlocking(Dispatchers.IO)` in `onTaskRemoved`/`onDestroy`.

### BUG-25: Non-atomic `recordPlay` and `addTrackToPlaylist` read-modify-write races
- **File:** `LibraryRepository.kt` (via `AstralDatabase`)
- **Symptom:** Rapid adds assign duplicate `position` values; concurrent plays lose `playCount` increments.
- **Root Cause:** Separate Room queries ran outside a transaction.
- **Fix:** Pass `AstralDatabase` to `LibraryRepository` and wrap both mutations in `database.withTransaction`.

### BUG-26: Disabling `"Ingat antrean terakhir"` leaves old queue data saved
- **File:** `UserPreferencesRepository.kt`
- **Symptom:** Toggling `"Ingat antrean terakhir"` back ON restores an obsolete prior queue.
- **Root Cause:** `setRememberLastQueue(false)` omitted clearing session keys.
- **Fix:** Remove playback session keys inside `dataStore.edit` when `enabled == false`.

---

## 5. UI, Navigation & Edge-to-Edge

### BUG-27: Translucent Liquid Glass bottom bar overlaps Empty / Loading / Error / Permission screens
- **Files:** `AstralStateViews.kt`, `SearchScreen.kt`
- **Symptom:** Centered full-screen states and secondary CTAs get obscured by `MiniPlayerBar` + `AstralBottomNav` in Liquid Glass mode (`navHostBottomPadding = 0.dp`).
- **Root Cause:** State views lacked `LocalAstralBottomBarPadding.current` compensation and scrollability on short screens.
- **Fix:** Apply `.padding(bottom = LocalAstralBottomBarPadding.current)` and `.verticalScroll(rememberScrollState())` on state views.

### BUG-28: Missing IME keyboard padding and display cutout insets
- **Files:** `AstralNavHost.kt`, `SearchScreen.kt`, `LibraryScreen.kt`, `TrackRow.kt`
- **Symptom:** Software keyboard covers bottom search rows and `"Playlist Baru"` field/Save button; landscape notches overlap screen edges.
- **Root Cause:** Missing `.imePadding()` on input views/sheets and missing `displayCutout` horizontal insets on `Scaffold`.
- **Fix:** Add `.imePadding()` on `SearchScreen`, `LibraryScreen` lists, and `TrackDetailSheet`; union `WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)` into `Scaffold`.

### BUG-29: `openFavoritesSignal` hijacks Playlists tab after tab switching
- **Files:** `AstralNavHost.kt`, `LibraryScreen.kt`, `PlaylistsScreen.kt`
- **Symptom:** Visiting Favorites from Home forces `Playlists` tab back into Favorites view whenever navigating away and returning.
- **Root Cause:** `openFavoritesSignal` stayed `> 0` permanently and re-triggered `LaunchedEffect(openFavoritesSignal)`.
- **Fix:** Pass `onFavoritesSignalConsumed` to reset the signal once applied.

### BUG-30: Screen rotation discards open modal sub-sheets, dialogs, and text inputs
- **Files:** `HomeScreen.kt`, `LibraryScreen.kt`, `FoldersScreen.kt`, `SearchScreen.kt`, `LibraryDetailScreens.kt`, `PlaylistsScreen.kt`, `SettingsScreen.kt`, `TrackRow.kt`, `NowPlayingSheet.kt`
- **Symptom:** Rotating resets `selectedTrackId`, dialogs, `AudioInfoSheet`, `LyricsPreviewSheet`, and typed input fields.
- **Root Cause:** Ephemeral UI state used `remember` instead of `rememberSaveable`.
- **Fix:** Convert UI state variables to `rememberSaveable` (storing `renameTargetId: Long?` cleanly for playlists).

### BUG-31: `QueueSheet` drag-and-drop double-swaps and conflicts with sheet dismiss
- **File:** `QueueSheet.kt`
- **Symptom:** Fast drags jump/skip tracks or trigger `ModalBottomSheet` swipe-down dismiss.
- **Root Cause:** Drag invoked async `onReorder` repeatedly before `StateFlow` re-emitted updated `visibleItemsInfo`.
- **Fix:** Keep local `workingQueue` state committed synchronously while dragging (`draggedEntryId`), emit reorder moves against local indices, and pass discrete or sequential swaps cleanly when drag finishes.

### BUG-32: Waveform scrubber commits on drag cancel and leaks `scrubFraction` across track transitions
- **Files:** `HairlineWaveform.kt`, `NowPlayingSheet.kt`
- **Symptom:** Canceling horizontal drag still triggers `onSeekFinished`; holding finger across song boundary seeks the next track.
- **Root Cause:** `HairlineWaveform` ignored `horizontalDrag(...)` return value and `NowPlayingSheet` did not key `scrubFraction` on `track.id`.
- **Fix:** Invoke `onSeekFinished` only when `horizontalDrag` returns `true` (add `onSeekCanceled` otherwise), and use `remember(track.id)` for `scrubFraction`.

### BUG-33: Empty route arguments crash Jetpack Navigation
- **File:** `AstralNavHost.kt`
- **Symptom:** Empty encoded `albumId` or `artistName` produces trailing slash route violating mandatory nav arg.
- **Root Cause:** `Base64` of empty string is empty.
- **Fix:** Guard blank IDs/names before calling `navController.navigate`.

---

## 6. 4 GB RAM Performance & Crash Risks

### BUG-34: Full library grouping and folder tree recompute on Main thread every 5s during playback
- **Files:** `AstralViewModel.kt`
- **Symptom:** Periodic 5-second UI stutters and GC pressure during playback + typing lag during search.
- **Root Cause:** `persistTickerJob` saves `lastPositionMs` every 5s -> DataStore emits `UserPreferences` -> `uiState` combine recomputed full filtering/album/artist grouping/folder tree on Main thread (`no flowOn(Dispatchers.Default)`) and `fuzzySearchFlow` regrouped albums/artists on every keystroke.
- **Fix:** Isolate UI-relevant preferences from volatile session fields (`lastPositionMs`/`lastQueue...`) via `distinctUntilChanged`, run `uiState` transforms on `.flowOn(Dispatchers.Default)`, and reuse grouped snapshots cleanly.

### BUG-35: Double-tap delete in `QueueSheet` deletes adjacent wrong track
- **Files:** `QueueSheet.kt`, `QueueOrderEngine.kt`, `PlaybackManager.kt`, `AstralViewModel.kt`
- **Symptom:** Fast double-tapping remove `X` removes two distinct tracks.
- **Root Cause:** Captured snapshot list `index` rather than immutable `entry.entryId`.
- **Fix:** Remove by `entry.entryId` atomically inside `QueueOrderEngine` / `PlaybackManager`.

### BUG-36: Concurrent scans toggle `isScanning = false` prematurely
- **File:** `AstralViewModel.kt`
- **Symptom:** Changing multiple scanner filters quickly hides loading progress while queued scans still run.
- **Root Cause:** Tracked boolean instead of active scan count.
- **Fix:** Maintain `activeScanCount` counter so `isScanning = activeScanCount > 0`.

### BUG-37: `HomeScreen` sorts `allTracks` on the Main thread during composition
- **Files:** `HomeScreen.kt`, `AstralViewModel.kt`
- **Symptom:** Every track metadata update sorts the entire library inside `@Composable HomeScreen`.
- **Root Cause:** `allTracks.sortedByDescending { it.dateAddedEpochSec }.take(8)` executed in composition.
- **Fix:** Precompute `newestTracks` in `AstralViewModel` on `Dispatchers.Default`.
