package com.k7sunny.nexv1;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.util.Log;
import androidx.core.content.ContextCompat;
import java.io.File;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Single application-scoped owner for all model & vision projector (mmproj) downloads.
 * Eliminates duplicate receivers/pollers across MainActivity and SettingsActivity,
 * survives minimize/process-death via persisted metadata, handles STATUS_PAUSED /
 * STATUS_SUCCESSFUL / missing-cursor recovery, checks free storage, supports cancellation,
 * and serializes integrity verification on a single background executor.
 */
public class ModelDownloadCoordinator {

    private static final String TAG = "NexDownloadCoord";
    private static final int POLL_INTERVAL_MS = 500;
    private static final long STORAGE_BUFFER_BYTES = 200L * 1024L * 1024L; // 200 MB headroom

    public static final String ASSET_MODEL = "model";
    public static final String ASSET_MMPROJ = "mmproj";

    public enum Status {
        IDLE,
        DOWNLOADING,
        PAUSED,
        VERIFYING,
        SUCCEEDED,
        FAILED,
        CANCELLED
    }

    public static class DownloadState {
        public final Status status;
        public final long downloadId;
        public final String modelKey;
        public final String assetType;
        public final long downloadedBytes;
        public final long totalBytes;
        public final int progressPercent;
        public final boolean indeterminate;
        public final String message;

        public DownloadState(
                Status status,
                long downloadId,
                String modelKey,
                String assetType,
                long downloadedBytes,
                long totalBytes,
                int progressPercent,
                boolean indeterminate,
                String message) {
            this.status = status;
            this.downloadId = downloadId;
            this.modelKey = modelKey;
            this.assetType = assetType;
            this.downloadedBytes = downloadedBytes;
            this.totalBytes = totalBytes;
            this.progressPercent = progressPercent;
            this.indeterminate = indeterminate;
            this.message = message;
        }

        public boolean isActive() {
            return status == Status.DOWNLOADING || status == Status.PAUSED || status == Status.VERIFYING;
        }

        public boolean isMmproj() {
            return ASSET_MMPROJ.equals(assetType);
        }

        public static DownloadState idle() {
            return new DownloadState(Status.IDLE, -1, null, null, 0, 0, 0, false, "");
        }
    }

    public interface Listener {
        void onDownloadStateChanged(DownloadState state);
    }

    private final Context appContext;
    private final PreferenceManager preferenceManager;
    private final ModelManager modelManager;
    private final DownloadManager downloadManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService verifyExecutor = Executors.newSingleThreadExecutor(r -> new Thread(r, "nex-verify-thread"));
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();

    private volatile DownloadState currentState = DownloadState.idle();
    private volatile boolean isVerifying = false;
    private Runnable pollRunnable;
    private boolean receiverRegistered = false;

    private final BroadcastReceiver downloadCompleteReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            long completedId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
            long activeId = preferenceManager.getActiveDownloadId();
            if (completedId == -1 || completedId != activeId) {
                return;
            }
            Log.d(TAG, "ACTION_DOWNLOAD_COMPLETE received for id=" + completedId);
            reconcileActiveDownload();
        }
    };

    public ModelDownloadCoordinator(Context context) {
        this.appContext = context.getApplicationContext();
        this.preferenceManager = new PreferenceManager(this.appContext);
        this.modelManager = new ModelManager(this.appContext);
        this.downloadManager = (DownloadManager) this.appContext.getSystemService(Context.DOWNLOAD_SERVICE);

        registerReceiverIfNeeded();
        syncState();
    }

    private void registerReceiverIfNeeded() {
        if (receiverRegistered) return;
        try {
            ContextCompat.registerReceiver(
                    appContext,
                    downloadCompleteReceiver,
                    new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                    ContextCompat.RECEIVER_EXPORTED
            );
            receiverRegistered = true;
        } catch (Exception e) {
            Log.e(TAG, "Failed to register download complete receiver", e);
        }
    }

    public void addListener(Listener listener) {
        if (listener == null) return;
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
        mainHandler.post(() -> listener.onDownloadStateChanged(currentState));
    }

    public void removeListener(Listener listener) {
        if (listener != null) {
            listeners.remove(listener);
        }
    }

    public DownloadState getState() {
        return currentState;
    }

    public boolean isAnyDownloadActive() {
        return currentState.isActive() || preferenceManager.getActiveDownloadId() != -1 || isVerifying;
    }

    public boolean isMmprojDownloadActiveFor(String modelKey) {
        DownloadState s = currentState;
        return s.isActive() && ASSET_MMPROJ.equals(s.assetType) && modelKey != null && modelKey.equals(s.modelKey);
    }

    public boolean isModelDownloadActiveFor(String modelKey) {
        DownloadState s = currentState;
        return s.isActive() && ASSET_MODEL.equals(s.assetType) && modelKey != null && modelKey.equals(s.modelKey);
    }

    /**
     * Reconciles persisted download state against Android DownloadManager.
     * Safe to call from Activity.onResume() or startup — handles missed broadcasts,
     * completed downloads while minimized/killed, paused downloads, and deleted rows.
     */
    public void syncState() {
        if (isVerifying) {
            return;
        }
        long activeId = preferenceManager.getActiveDownloadId();
        if (activeId == -1) {
            stopPolling();
            if (currentState.isActive()) {
                publishState(DownloadState.idle());
            }
            return;
        }
        reconcileActiveDownload();
    }

    public boolean startModelDownload(String modelKey) {
        if (modelKey == null || modelKey.isEmpty()) return false;
        if (isAnyDownloadActive()) {
            Log.w(TAG, "Ignoring startModelDownload(" + modelKey + ") — another download is already active.");
            return false;
        }

        // If core model is already downloaded & verified, route cleanly to mmproj instead.
        if (modelManager.isModelDownloadedFast(modelKey)) {
            return startMmprojDownload(modelKey);
        }

        long requiredBytes = modelManager.getExpectedDownloadBytes(modelKey, false) + STORAGE_BUFFER_BYTES;
        if (!hasEnoughStorage(requiredBytes)) {
            String msg = "Not enough free storage. Need at least " + formatBytes(requiredBytes) + ".";
            publishState(new DownloadState(Status.FAILED, -1, modelKey, ASSET_MODEL, 0, 0, 0, false, msg));
            return false;
        }

        String url = modelManager.getModelUrl(modelKey);
        File destFile = new File(modelManager.getModelDirectory(), modelManager.getModelFileName(modelKey));
        // Clean only this model file (never wipe an unrelated or valid mmproj)
        modelManager.cleanupModelFileOnly(modelKey);

        return enqueueDownload(
                modelKey,
                ASSET_MODEL,
                url,
                destFile,
                "Downloading Nex AI Model (" + modelManager.getModelDisplayName(modelKey) + ")",
                "Preparing your offline AI engine..."
        );
    }

    public boolean startMmprojDownload(String modelKey) {
        if (modelKey == null || modelKey.isEmpty()) return false;
        if (isAnyDownloadActive()) {
            Log.w(TAG, "Ignoring startMmprojDownload(" + modelKey + ") — another download is already active.");
            return false;
        }

        String url = modelManager.getMmprojUrl(modelKey);
        File destFile = modelManager.getMmprojFile(modelKey);
        if (url == null || destFile == null) {
            publishState(new DownloadState(Status.FAILED, -1, modelKey, ASSET_MMPROJ, 0, 0, 0, false, "Vision projector unavailable for this model."));
            return false;
        }

        long requiredBytes = modelManager.getExpectedDownloadBytes(modelKey, true) + STORAGE_BUFFER_BYTES;
        if (!hasEnoughStorage(requiredBytes)) {
            String msg = "Not enough free storage for Vision. Need at least " + formatBytes(requiredBytes) + ".";
            publishState(new DownloadState(Status.FAILED, -1, modelKey, ASSET_MMPROJ, 0, 0, 0, false, msg));
            return false;
        }

        modelManager.cleanupMmprojFileOnly(modelKey);

        return enqueueDownload(
                modelKey,
                ASSET_MMPROJ,
                url,
                destFile,
                "Downloading Vision Projector (" + modelManager.getModelDisplayName(modelKey) + ")",
                "Preparing offline image analysis & OCR..."
        );
    }

    private boolean enqueueDownload(
            String modelKey,
            String assetType,
            String url,
            File destFile,
            String title,
            String description) {
        if (downloadManager == null) {
            publishState(new DownloadState(Status.FAILED, -1, modelKey, assetType, 0, 0, 0, false, "Download service unavailable."));
            return false;
        }

        try {
            if (destFile.exists() && !destFile.delete()) {
                Log.w(TAG, "Could not delete stale file before enqueue: " + destFile.getAbsolutePath());
            }

            boolean wifiOnly = preferenceManager.isDownloadWifiOnly();
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url))
                    .setTitle(title)
                    .setDescription(description)
                    .setDestinationUri(Uri.fromFile(destFile))
                    .setAllowedOverMetered(!wifiOnly)
                    .setAllowedOverRoaming(!wifiOnly)
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE);

            long id = downloadManager.enqueue(request);
            if (id <= 0) {
                publishState(new DownloadState(Status.FAILED, -1, modelKey, assetType, 0, 0, 0, false, "Failed to queue download. Please try again."));
                return false;
            }

            preferenceManager.setActiveDownloadMeta(id, modelKey, assetType);
            String label = ASSET_MMPROJ.equals(assetType) ? "vision projector" : "model";
            publishState(new DownloadState(
                    Status.DOWNLOADING,
                    id,
                    modelKey,
                    assetType,
                    0,
                    0,
                    0,
                    true,
                    "Starting " + label + " download..."
            ));
            startPolling();
            return true;
        } catch (Exception e) {
            Log.e(TAG, "enqueueDownload failed", e);
            clearPersistedMeta();
            publishState(new DownloadState(Status.FAILED, -1, modelKey, assetType, 0, 0, 0, false, "Download failed to start: " + e.getMessage()));
            return false;
        }
    }

    public void cancelActiveDownload() {
        long activeId = preferenceManager.getActiveDownloadId();
        String modelKey = preferenceManager.getActiveDownloadModelKey();
        String assetType = preferenceManager.getActiveDownloadAssetType();

        stopPolling();
        if (downloadManager != null && activeId != -1) {
            try {
                downloadManager.remove(activeId);
            } catch (Exception e) {
                Log.w(TAG, "Error removing download id=" + activeId, e);
            }
        }

        if (modelKey != null) {
            if (ASSET_MMPROJ.equals(assetType)) {
                modelManager.cleanupMmprojFileOnly(modelKey);
            } else {
                modelManager.cleanupModelFileOnly(modelKey);
            }
        }

        clearPersistedMeta();
        publishState(new DownloadState(
                Status.CANCELLED,
                -1,
                modelKey,
                assetType,
                0,
                0,
                0,
                false,
                "Download cancelled."
        ));
    }

    /**
     * Triggers serialized background verification for an unverified file already on disk.
     */
    public void verifyExistingAsset(String modelKey, String assetType) {
        if (isVerifying || modelKey == null || assetType == null) return;
        startVerification(modelKey, assetType, -1);
    }

    private void startPolling() {
        if (pollRunnable != null) return;
        pollRunnable = new Runnable() {
            @Override
            public void run() {
                if (preferenceManager.getActiveDownloadId() == -1 || isVerifying) {
                    stopPolling();
                    return;
                }
                reconcileActiveDownload();
                if (preferenceManager.getActiveDownloadId() != -1 && !isVerifying) {
                    mainHandler.postDelayed(this, POLL_INTERVAL_MS);
                } else {
                    stopPolling();
                }
            }
        };
        mainHandler.post(pollRunnable);
    }

    private void stopPolling() {
        if (pollRunnable != null) {
            mainHandler.removeCallbacks(pollRunnable);
            pollRunnable = null;
        }
    }

    private void reconcileActiveDownload() {
        long activeId = preferenceManager.getActiveDownloadId();
        if (activeId == -1 || downloadManager == null) {
            stopPolling();
            clearPersistedMeta();
            publishState(DownloadState.idle());
            return;
        }

        String modelKey = preferenceManager.getActiveDownloadModelKey();
        if (modelKey == null || modelKey.isEmpty()) {
            modelKey = preferenceManager.getSelectedModel();
        }
        String assetType = preferenceManager.getActiveDownloadAssetType();
        if (assetType == null || assetType.isEmpty()) {
            assetType = modelManager.isModelDownloadedFast(modelKey) ? ASSET_MMPROJ : ASSET_MODEL;
        }

        DownloadManager.Query query = new DownloadManager.Query().setFilterById(activeId);
        try (Cursor cursor = downloadManager.query(query)) {
            if (cursor == null || !cursor.moveToFirst()) {
                // Download row vanished (e.g., user canceled from system notification shade)
                Log.w(TAG, "Download row missing for id=" + activeId + "; resetting stale state.");
                stopPolling();
                clearPersistedMeta();
                publishState(new DownloadState(
                        Status.CANCELLED,
                        -1,
                        modelKey,
                        assetType,
                        0,
                        0,
                        0,
                        false,
                        "Download was removed or cancelled."
                ));
                return;
            }

            int statusCol = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
            int reasonCol = cursor.getColumnIndex(DownloadManager.COLUMN_REASON);
            int downloadedCol = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR);
            int totalCol = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES);

            int status = statusCol != -1 ? cursor.getInt(statusCol) : -1;
            int reason = reasonCol != -1 ? cursor.getInt(reasonCol) : -1;
            long downloaded = downloadedCol != -1 ? cursor.getLong(downloadedCol) : 0;
            long total = totalCol != -1 ? cursor.getLong(totalCol) : 0;

            if (status == DownloadManager.STATUS_SUCCESSFUL) {
                stopPolling();
                clearPersistedMeta();
                startVerification(modelKey, assetType, activeId);
                return;
            }

            if (status == DownloadManager.STATUS_FAILED) {
                stopPolling();
                clearPersistedMeta();
                if (ASSET_MMPROJ.equals(assetType)) {
                    modelManager.cleanupMmprojFileOnly(modelKey);
                } else {
                    modelManager.cleanupModelFileOnly(modelKey);
                }
                publishState(new DownloadState(
                        Status.FAILED,
                        -1,
                        modelKey,
                        assetType,
                        downloaded,
                        total,
                        0,
                        false,
                        describeFailureReason(reason)
                ));
                return;
            }

            if (status == DownloadManager.STATUS_PAUSED) {
                int percent = total > 0 ? (int) Math.min(100, (downloaded * 100L) / total) : 0;
                publishState(new DownloadState(
                        Status.PAUSED,
                        activeId,
                        modelKey,
                        assetType,
                        downloaded,
                        total,
                        percent,
                        total <= 0,
                        describePauseReason(reason, downloaded, total)
                ));
                startPolling();
                return;
            }

            // STATUS_RUNNING or STATUS_PENDING
            boolean indeterminate = total <= 0;
            int percent = total > 0 ? (int) Math.min(100, (downloaded * 100L) / total) : 0;
            String label = ASSET_MMPROJ.equals(assetType) ? "vision projector" : "model";
            String msg;
            if (status == DownloadManager.STATUS_PENDING) {
                msg = "Waiting to start " + label + " download...";
            } else if (total > 0) {
                msg = "Downloading " + label + "... " + formatBytes(downloaded) + " / " + formatBytes(total) + " (" + percent + "%)";
            } else {
                msg = "Downloading " + label + "... Please wait.";
            }

            publishState(new DownloadState(
                    Status.DOWNLOADING,
                    activeId,
                    modelKey,
                    assetType,
                    downloaded,
                    total,
                    percent,
                    indeterminate,
                    msg
            ));
            startPolling();
        } catch (Exception e) {
            Log.e(TAG, "Failed querying DownloadManager", e);
        }
    }

    private void startVerification(String modelKey, String assetType, long completedId) {
        if (isVerifying) return;
        isVerifying = true;

        String label = ASSET_MMPROJ.equals(assetType) ? "vision projector" : "AI model";
        publishState(new DownloadState(
                Status.VERIFYING,
                completedId,
                modelKey,
                assetType,
                0,
                0,
                100,
                true,
                "Verifying " + label + " integrity (SHA-256)..."
        ));

        verifyExecutor.execute(() -> {
            boolean ok;
            if (ASSET_MMPROJ.equals(assetType)) {
                ok = modelManager.verifyMmprojIntegrity(modelKey);
                if (!ok) {
                    modelManager.cleanupMmprojFileOnly(modelKey);
                }
            } else {
                ok = modelManager.verifyModelIntegrity(modelKey);
                if (!ok) {
                    modelManager.cleanupModelFileOnly(modelKey);
                }
            }

            isVerifying = false;
            if (ok) {
                publishState(new DownloadState(
                        Status.SUCCEEDED,
                        -1,
                        modelKey,
                        assetType,
                        0,
                        0,
                        100,
                        false,
                        ASSET_MMPROJ.equals(assetType)
                                ? "Vision projector ready!"
                                : modelManager.getModelDisplayName(modelKey) + " ready!"
                ));
            } else {
                publishState(new DownloadState(
                        Status.FAILED,
                        -1,
                        modelKey,
                        assetType,
                        0,
                        0,
                        0,
                        false,
                        "Verification failed (incomplete or corrupted " + label + "). Tap to retry."
                ));
            }
        });
    }

    private void clearPersistedMeta() {
        preferenceManager.clearActiveDownloadMeta();
    }

    private void publishState(DownloadState state) {
        currentState = state;
        mainHandler.post(() -> {
            for (Listener l : listeners) {
                l.onDownloadStateChanged(state);
            }
        });
    }

    private boolean hasEnoughStorage(long requiredBytes) {
        try {
            File dir = modelManager.getModelDirectory();
            StatFs statFs = new StatFs(dir.getAbsolutePath());
            long available = statFs.getAvailableBytes();
            return available >= requiredBytes;
        } catch (Exception e) {
            Log.w(TAG, "StatFs check failed, proceeding optimistically", e);
            return true;
        }
    }

    private static String describePauseReason(int reason, long downloaded, long total) {
        String progress = total > 0 ? " (" + formatBytes(downloaded) + " / " + formatBytes(total) + ")" : "";
        switch (reason) {
            case DownloadManager.PAUSED_QUEUED_FOR_WIFI:
                return "Paused — waiting for Wi-Fi" + progress;
            case DownloadManager.PAUSED_WAITING_FOR_NETWORK:
                return "Paused — waiting for network connection" + progress;
            case DownloadManager.PAUSED_WAITING_TO_RETRY:
                return "Paused — retrying shortly" + progress;
            default:
                return "Download paused" + progress;
        }
    }

    private static String describeFailureReason(int reason) {
        switch (reason) {
            case DownloadManager.ERROR_INSUFFICIENT_SPACE:
                return "Download failed: not enough storage space.";
            case DownloadManager.ERROR_HTTP_DATA_ERROR:
                return "Download failed: network data error. Tap to retry.";
            case DownloadManager.ERROR_FILE_ERROR:
                return "Download failed: storage write error.";
            case DownloadManager.ERROR_CANNOT_RESUME:
                return "Download interrupted and could not resume. Tap to retry.";
            case DownloadManager.ERROR_TOO_MANY_REDIRECTS:
                return "Download failed: too many redirects.";
            case DownloadManager.ERROR_DEVICE_NOT_FOUND:
                return "Download failed: storage unavailable.";
            default:
                return "Download failed (code " + reason + "). Tap to retry.";
        }
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024L * 1024L) return String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024L * 1024L) return String.format(java.util.Locale.US, "%.0f MB", bytes / (1024.0 * 1024.0));
        return String.format(java.util.Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }
}
