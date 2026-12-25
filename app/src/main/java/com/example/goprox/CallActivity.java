
package com.example.goprox;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.functions.FirebaseFunctions;

import java.util.Collections;
import java.util.Map;

import io.agora.rtc2.ChannelMediaOptions;
import io.agora.rtc2.Constants;
import io.agora.rtc2.IRtcEngineEventHandler;
import io.agora.rtc2.RtcEngine;
import io.agora.rtc2.RtcEngineConfig;
import io.agora.rtc2.video.VideoCanvas;
import io.agora.rtc2.video.VideoEncoderConfiguration;

public class CallActivity extends AppCompatActivity {

    private static final int PERM_REQ = 22;

    private static final String[] PERMISSIONS = {
            android.Manifest.permission.CAMERA,
            android.Manifest.permission.RECORD_AUDIO
    };

    private FrameLayout flRemote;
    private FrameLayout flLocal;

    private ImageButton btnMute;
    private ImageButton btnCamera;
    private ImageButton btnEndCall;
    private ImageButton btnSpeaker;

    private TextView tvRemoteName;
    private TextView tvCallTimer;

    private RtcEngine rtcEngine;

    private FirebaseFirestore db;
    private ListenerRegistration callEndListener;

    private Handler mainHandler;
    private Handler timerHandler;

    private Runnable timerRunnable;

    private MediaPlayer connectTonePlayer;
    private MediaPlayer disconnectTonePlayer;

    private volatile boolean ending = false;
    private volatile boolean cleanupStarted = false;

    private boolean isMuted = false;
    private boolean isCameraOn = false;
    private boolean isSpeaker = true;

    private boolean callConnected = false;
    private boolean tokenRequestInProgress = false;

    private int localUid;

    private String channelName;
    private String currentUserId;
    private String otherUserId;
    private String remoteUserName;
    private String serviceTitle;

    private long callStartTime = 0;

    private float dX;
    private float dY;

    private final IRtcEngineEventHandler eventHandler =
            new IRtcEngineEventHandler() {

                @Override
                public void onUserJoined(int uid, int elapsed) {

                    runOnUiThread(() -> {

                        if (ending || cleanupStarted || callConnected) {
                            return;
                        }

                        callConnected = true;

                        playConnectTone();

                        setupRemoteVideo(uid);

                        startCallTimer();
                    });
                }

                @Override
                public void onUserOffline(int uid, int reason) {

                    runOnUiThread(() -> {

                        if (ending || cleanupStarted) {
                            return;
                        }

                        ending = true;

                        playDisconnectTone();

                        if (mainHandler != null) {

                            mainHandler.postDelayed(
                                    CallActivity.this::cleanupAndFinish,
                                    1200
                            );

                        } else {

                            cleanupAndFinish();
                        }
                    });
                }

                @Override
                public void onRemoteVideoStateChanged(
                        int uid,
                        int state,
                        int reason,
                        int elapsed
                ) {

                    runOnUiThread(() -> {

                        if (ending || cleanupStarted) {
                            return;
                        }

                        if (state == Constants.REMOTE_VIDEO_STATE_DECODING) {

                            setupRemoteVideo(uid);

                        } else if (state == Constants.REMOTE_VIDEO_STATE_STOPPED) {

                            if (flRemote != null) {

                                flRemote.removeAllViews();

                                flRemote.setBackgroundColor(Color.BLACK);
                            }
                        }
                    });
                }

                @Override
                public void onJoinChannelSuccess(
                        String channel,
                        int uid,
                        int elapsed
                ) {

                    runOnUiThread(() -> {

                        if (ending || cleanupStarted) {
                            return;
                        }

                        if (!callConnected && tvCallTimer != null) {
                            tvCallTimer.setVisibility(View.GONE);
                        }

                        updateNameLabel();
                    });
                }

                @Override
                public void onTokenPrivilegeWillExpire(String token) {

                    runOnUiThread(() -> requestAgoraToken(true));
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {

        super.onCreate(savedInstanceState);

        setContentView(R.layout.activity_call);

        mainHandler = new Handler(Looper.getMainLooper());
        timerHandler = new Handler(Looper.getMainLooper());

        Intent intent = getIntent();

        channelName = intent.getStringExtra("channelName");
        currentUserId = intent.getStringExtra("currentUid");
        otherUserId = intent.getStringExtra("otherUserId");
        remoteUserName = intent.getStringExtra("remoteUserName");
        serviceTitle = intent.getStringExtra("serviceTitle");

        if (!validateCallData()) {

            showErrorAndFinish("Call data error");

            return;
        }

        FirebaseUser firebaseUser =
                FirebaseAuth.getInstance().getCurrentUser();

        if (firebaseUser == null
                || !currentUserId.equals(firebaseUser.getUid())) {

            showErrorAndFinish("Authentication error");

            return;
        }

        db = FirebaseFirestore.getInstance();

        if (!initViews()) {
            return;
        }

        setupViews();

        listenForCallEnd();

        if (checkPermissions()) {

            initAgora();

        } else {

            ActivityCompat.requestPermissions(
                    this,
                    PERMISSIONS,
                    PERM_REQ
            );
        }
    }

    private boolean validateCallData() {

        if (channelName == null
                || channelName.trim().isEmpty()
                || currentUserId == null
                || currentUserId.trim().isEmpty()
                || otherUserId == null
                || otherUserId.trim().isEmpty()) {

            return false;
        }

        if (currentUserId.equals(otherUserId)) {
            return false;
        }

        String expectedChannel;

        if (currentUserId.compareTo(otherUserId) < 0) {

            expectedChannel = currentUserId + "_" + otherUserId;

        } else {

            expectedChannel = otherUserId + "_" + currentUserId;
        }

        return channelName.equals(expectedChannel);
    }

    private void showErrorAndFinish(String message) {

        Toast.makeText(
                this,
                message,
                Toast.LENGTH_SHORT
        ).show();

        finish();
    }

    private boolean initViews() {

        flRemote = findViewById(R.id.flRemoteVideo);
        flLocal = findViewById(R.id.flLocalVideo);

        btnMute = findViewById(R.id.btnMute);
        btnCamera = findViewById(R.id.btnCamera);
        btnEndCall = findViewById(R.id.btnEndCall);
        btnSpeaker = findViewById(R.id.btnSpeaker);

        tvRemoteName = findViewById(R.id.tvRemoteName);
        tvCallTimer = findViewById(R.id.tvCallTimer);

        if (flRemote == null
                || flLocal == null
                || btnEndCall == null) {

            Toast.makeText(
                    this,
                    "UI initialization error",
                    Toast.LENGTH_SHORT
            ).show();

            finish();

            return false;
        }

        flRemote.setBackgroundColor(Color.BLACK);

        if (tvCallTimer != null) {
            tvCallTimer.setVisibility(View.GONE);
        }

        return true;
    }

    private void setupViews() {

        flLocal.setOnTouchListener((view, event) -> {

            if (view == null || event == null) {
                return false;
            }

            switch (event.getAction()) {

                case MotionEvent.ACTION_DOWN:

                    dX = view.getX() - event.getRawX();
                    dY = view.getY() - event.getRawY();

                    return true;

                case MotionEvent.ACTION_MOVE:

                    view.animate()
                            .x(event.getRawX() + dX)
                            .y(event.getRawY() + dY)
                            .setDuration(0)
                            .start();

                    return true;

                default:
                    return true;
            }
        });

        btnEndCall.setOnClickListener(view -> endCall());

        if (btnMute != null) {

            btnMute.setOnClickListener(view -> {

                if (ending || cleanupStarted || rtcEngine == null) {
                    return;
                }

                isMuted = !isMuted;

                rtcEngine.muteLocalAudioStream(isMuted);

                btnMute.setImageResource(
                        isMuted
                                ? R.drawable.ic_mic_off
                                : R.drawable.ic_mic_on
                );
            });
        }

        if (btnCamera != null) {

            btnCamera.setOnClickListener(view -> {

                if (ending || cleanupStarted || rtcEngine == null) {
                    return;
                }

                isCameraOn = !isCameraOn;

                rtcEngine.muteLocalVideoStream(!isCameraOn);

                flLocal.setVisibility(
                        isCameraOn
                                ? View.VISIBLE
                                : View.INVISIBLE
                );

                btnCamera.setImageResource(
                        isCameraOn
                                ? R.drawable.ic_camera_on
                                : R.drawable.ic_camera_off
                );
            });
        }

        if (btnSpeaker != null) {

            btnSpeaker.setOnClickListener(view -> {

                if (ending || cleanupStarted || rtcEngine == null) {
                    return;
                }

                isSpeaker = !isSpeaker;

                rtcEngine.setEnableSpeakerphone(isSpeaker);

                btnSpeaker.setImageResource(
                        isSpeaker
                                ? R.drawable.ic_speaker_on
                                : R.drawable.ic_speaker_off
                );
            });
        }
    }

    private void updateNameLabel() {

        if (tvRemoteName == null) {
            return;
        }

        String display =
                remoteUserName == null || remoteUserName.trim().isEmpty()
                        ? "User"
                        : remoteUserName;

        if (serviceTitle != null && !serviceTitle.trim().isEmpty()) {

            display += " • " + serviceTitle;
        }

        tvRemoteName.setText(display);
    }

    private void listenForCallEnd() {

        if (db == null || currentUserId == null) {
            return;
        }

        callEndListener = db.collection("calls")
                .document(currentUserId)
                .addSnapshotListener((snapshot, error) -> {

                    if (error != null || ending || cleanupStarted) {
                        return;
                    }

                    if (snapshot == null || !snapshot.exists()) {

                        handleRemoteCallEnd();

                        return;
                    }

                    if (!isValidActiveCallDocument(snapshot)) {

                        handleRemoteCallEnd();
                    }
                });
    }

    private boolean isValidActiveCallDocument(
            @NonNull DocumentSnapshot snapshot
    ) {

        String callerId = snapshot.getString("callerId");
        String calleeId = snapshot.getString("calleeId");
        String documentChannel = snapshot.getString("channelName");
        String documentCallId = snapshot.getString("callId");
        String status = snapshot.getString("status");

        if (callerId == null
                || calleeId == null
                || documentChannel == null
                || documentCallId == null
                || status == null) {

            return false;
        }

        boolean participantsMatch =
                (callerId.equals(currentUserId)
                        && calleeId.equals(otherUserId))
                        ||
                        (callerId.equals(otherUserId)
                                && calleeId.equals(currentUserId));

        return participantsMatch
                && documentChannel.equals(channelName)
                && documentCallId.equals(channelName)
                && status.equals("accepted");
    }

    private void handleRemoteCallEnd() {

        if (ending || cleanupStarted) {
            return;
        }

        ending = true;

        runOnUiThread(() -> {

            if (cleanupStarted) {
                return;
            }

            playDisconnectTone();

            if (mainHandler != null) {

                mainHandler.postDelayed(
                        this::cleanupAndFinish,
                        1200
                );

            } else {

                cleanupAndFinish();
            }
        });
    }

    private void endCall() {

        if (ending || cleanupStarted) {
            return;
        }

        ending = true;

        playDisconnectTone();

        if (db == null
                || currentUserId == null
                || otherUserId == null) {

            cleanupAndFinish();

            return;
        }

        db.runBatch(batch -> {

            batch.delete(
                    db.collection("calls").document(currentUserId)
            );

            batch.delete(
                    db.collection("calls").document(otherUserId)
            );

        }).addOnFailureListener(error -> {

            if (!isFinishing() && !cleanupStarted) {

                Toast.makeText(
                        this,
                        "Could not end call on server",
                        Toast.LENGTH_SHORT
                ).show();
            }

        });

        if (mainHandler != null) {

            mainHandler.postDelayed(
                    this::cleanupAndFinish,
                    1200
            );

        } else {

            cleanupAndFinish();
        }
    }

    private void cleanupAndFinish() {

        if (Looper.myLooper() != Looper.getMainLooper()) {

            runOnUiThread(this::cleanupAndFinish);

            return;
        }

        if (cleanupStarted) {
            return;
        }

        cleanupStarted = true;
        ending = true;

        if (callEndListener != null) {

            callEndListener.remove();

            callEndListener = null;
        }

        stopCallTimer();

        stopAllMedia();

        if (rtcEngine != null) {

            try {
                rtcEngine.stopPreview();
            } catch (Exception ignored) {
            }

            try {
                rtcEngine.leaveChannel();
            } catch (Exception ignored) {
            }

            try {
                RtcEngine.destroy();
            } catch (Exception ignored) {
            }

            rtcEngine = null;
        }

        if (mainHandler != null) {

            mainHandler.removeCallbacksAndMessages(null);

            mainHandler = null;
        }

        if (timerHandler != null) {

            timerHandler.removeCallbacksAndMessages(null);

            timerHandler = null;
        }

        CallManager.getInstance().setInCall(false);
        CallManager.getInstance().resumeListening();

        if (!isFinishing()) {
            finish();
        }
    }

    private void startCallTimer() {

        if (timerHandler == null || cleanupStarted) {
            return;
        }

        callStartTime = System.currentTimeMillis();

        timerRunnable = new Runnable() {

            @Override
            public void run() {

                if (ending
                        || cleanupStarted
                        || tvCallTimer == null
                        || timerHandler == null) {

                    return;
                }

                long elapsed =
                        System.currentTimeMillis() - callStartTime;

                long totalSeconds = elapsed / 1000;

                long minutes = totalSeconds / 60;
                long seconds = totalSeconds % 60;

                tvCallTimer.setText(
                        String.format(
                                java.util.Locale.US,
                                "%02d:%02d",
                                minutes,
                                seconds
                        )
                );

                tvCallTimer.setVisibility(View.VISIBLE);

                timerHandler.postDelayed(this, 1000);
            }
        };

        timerHandler.post(timerRunnable);
    }

    private void stopCallTimer() {

        if (timerHandler != null && timerRunnable != null) {

            timerHandler.removeCallbacks(timerRunnable);
        }

        timerRunnable = null;
    }

    private void playConnectTone() {

        if (ending || cleanupStarted) {
            return;
        }

        try {

            stopConnectTone();

            connectTonePlayer = MediaPlayer.create(
                    this,
                    R.raw.call_connect
            );

            if (connectTonePlayer != null) {

                connectTonePlayer.setOnCompletionListener(player -> {

                    try {
                        player.release();
                    } catch (Exception ignored) {
                    }

                    if (connectTonePlayer == player) {
                        connectTonePlayer = null;
                    }
                });

                connectTonePlayer.start();
            }

        } catch (Exception ignored) {
            stopConnectTone();
        }
    }

    private void playDisconnectTone() {

        if (disconnectTonePlayer != null || cleanupStarted) {
            return;
        }

        try {

            disconnectTonePlayer = MediaPlayer.create(
                    this,
                    R.raw.call_disconnect
            );

            if (disconnectTonePlayer != null) {

                disconnectTonePlayer.setOnCompletionListener(player -> {

                    try {
                        player.release();
                    } catch (Exception ignored) {
                    }

                    if (disconnectTonePlayer == player) {
                        disconnectTonePlayer = null;
                    }
                });

                disconnectTonePlayer.start();
            }

        } catch (Exception ignored) {
            stopDisconnectTone();
        }
    }

    private void stopConnectTone() {

        if (connectTonePlayer == null) {
            return;
        }

        try {

            if (connectTonePlayer.isPlaying()) {
                connectTonePlayer.stop();
            }

        } catch (Exception ignored) {
        }

        try {
            connectTonePlayer.release();
        } catch (Exception ignored) {
        }

        connectTonePlayer = null;
    }

    private void stopDisconnectTone() {

        if (disconnectTonePlayer == null) {
            return;
        }

        try {

            if (disconnectTonePlayer.isPlaying()) {
                disconnectTonePlayer.stop();
            }

        } catch (Exception ignored) {
        }

        try {
            disconnectTonePlayer.release();
        } catch (Exception ignored) {
        }

        disconnectTonePlayer = null;
    }

    private void stopAllMedia() {

        stopConnectTone();
        stopDisconnectTone();
    }

    private void initAgora() {

        if (ending || cleanupStarted) {
            return;
        }

        try {

            RtcEngineConfig config = new RtcEngineConfig();

            config.mContext = getApplicationContext();
            config.mAppId = BuildConfig.AGORA_APP_ID;
            config.mEventHandler = eventHandler;

            rtcEngine = RtcEngine.create(config);

        } catch (Exception error) {

            showAgoraError("Agora initialization failed");

            cleanupAndFinish();

            return;
        }

        if (rtcEngine == null) {

            showAgoraError("Agora initialization failed");

            cleanupAndFinish();

            return;
        }

        try {

            VideoEncoderConfiguration videoConfig =
                    new VideoEncoderConfiguration(
                            VideoEncoderConfiguration.VD_1280x720,
                            VideoEncoderConfiguration.FRAME_RATE.FRAME_RATE_FPS_30,
                            VideoEncoderConfiguration.STANDARD_BITRATE,
                            VideoEncoderConfiguration.ORIENTATION_MODE.ORIENTATION_MODE_ADAPTIVE,
                            VideoEncoderConfiguration.MIRROR_MODE_TYPE.MIRROR_MODE_AUTO
                    );

            videoConfig.degradationPrefer =
                    VideoEncoderConfiguration.DEGRADATION_PREFERENCE.MAINTAIN_QUALITY;

            videoConfig.minBitrate =
                    VideoEncoderConfiguration.DEFAULT_MIN_BITRATE;

            rtcEngine.setVideoEncoderConfiguration(videoConfig);

            rtcEngine.enableVideo();
            rtcEngine.enableAudio();

            rtcEngine.setAudioProfile(
                    Constants.AUDIO_PROFILE_MUSIC_HIGH_QUALITY_STEREO,
                    Constants.AUDIO_SCENARIO_GAME_STREAMING
            );

            rtcEngine.setEnableSpeakerphone(true);

            rtcEngine.adjustRecordingSignalVolume(400);
            rtcEngine.adjustPlaybackSignalVolume(400);
            rtcEngine.setInEarMonitoringVolume(400);

            rtcEngine.muteLocalVideoStream(true);
            rtcEngine.muteLocalAudioStream(false);

            if (flLocal != null) {
                flLocal.setVisibility(View.INVISIBLE);
            }

            if (btnCamera != null) {
                btnCamera.setImageResource(R.drawable.ic_camera_off);
            }

            if (btnMute != null) {
                btnMute.setImageResource(R.drawable.ic_mic_on);
            }

            joinChannel();

        } catch (Exception error) {

            showAgoraError("Agora setup failed");

            cleanupAndFinish();
        }
    }

    private void setupLocalVideo() {

        if (ending
                || cleanupStarted
                || rtcEngine == null
                || flLocal == null) {

            return;
        }

        try {

            SurfaceView surfaceView = new SurfaceView(this);

            surfaceView.setZOrderMediaOverlay(true);

            flLocal.removeAllViews();
            flLocal.addView(surfaceView);

            rtcEngine.setupLocalVideo(
                    new VideoCanvas(
                            surfaceView,
                            VideoCanvas.RENDER_MODE_HIDDEN,
                            localUid
                    )
            );

            rtcEngine.startPreview();

        } catch (Exception error) {

            showAgoraError("Camera initialization failed");
        }
    }

    private void setupRemoteVideo(int uid) {

        if (ending
                || cleanupStarted
                || rtcEngine == null
                || flRemote == null
                || uid == localUid) {

            return;
        }

        try {

            SurfaceView surfaceView = new SurfaceView(this);

            FrameLayout.LayoutParams params =
                    new FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT
                    );

            surfaceView.setLayoutParams(params);
            surfaceView.setZOrderMediaOverlay(false);

            flRemote.removeAllViews();
            flRemote.setBackgroundColor(Color.TRANSPARENT);
            flRemote.addView(surfaceView);

            rtcEngine.setupRemoteVideo(
                    new VideoCanvas(
                            surfaceView,
                            VideoCanvas.RENDER_MODE_HIDDEN,
                            uid
                    )
            );

            updateNameLabel();

        } catch (Exception error) {

            flRemote.setBackgroundColor(Color.BLACK);
        }
    }

    private void joinChannel() {

        if (ending
                || cleanupStarted
                || rtcEngine == null
                || channelName == null) {

            return;
        }

        requestAgoraToken(false);
    }

    private void requestAgoraToken(boolean renew) {

        if (ending
                || cleanupStarted
                || rtcEngine == null
                || channelName == null
                || tokenRequestInProgress) {

            return;
        }

        tokenRequestInProgress = true;

        FirebaseFunctions.getInstance("europe-west1")
                .getHttpsCallable("getAgoraCallToken")
                .call(Collections.singletonMap("channelName", channelName))
                .addOnSuccessListener(result -> {

                    tokenRequestInProgress = false;

                    if (ending || cleanupStarted || rtcEngine == null) {
                        return;
                    }

                    Object response = result.getData();

                    if (!(response instanceof Map)) {

                        handleTokenFailure();

                        return;
                    }

                    Map<?, ?> tokenData = (Map<?, ?>) response;

                    Object tokenValue = tokenData.get("token");
                    Object uidValue = tokenData.get("uid");
                    Object appIdValue = tokenData.get("appId");

                    if (!(tokenValue instanceof String)
                            || !(uidValue instanceof Number)
                            || !BuildConfig.AGORA_APP_ID.equals(appIdValue)) {

                        handleTokenFailure();

                        return;
                    }

                    String token = (String) tokenValue;

                    int authorizedUid =
                            ((Number) uidValue).intValue();

                    if (token.trim().isEmpty() || authorizedUid <= 0) {

                        handleTokenFailure();

                        return;
                    }

                    if (renew) {

                        if (authorizedUid != localUid) {

                            handleTokenFailure();

                            return;
                        }

                        int resultCode = rtcEngine.renewToken(token);

                        if (resultCode < 0) {
                            handleTokenFailure();
                        }

                        return;
                    }

                    localUid = authorizedUid;

                    setupLocalVideo();

                    joinChannelWithToken(token);
                })
                .addOnFailureListener(error -> {

                    tokenRequestInProgress = false;

                    handleTokenFailure();
                });
    }

    private void handleTokenFailure() {

        if (ending || cleanupStarted) {
            return;
        }

        Toast.makeText(
                this,
                "Secure call authorization failed",
                Toast.LENGTH_SHORT
        ).show();

        cleanupAndFinish();
    }

    private void joinChannelWithToken(String token) {

        if (ending
                || cleanupStarted
                || rtcEngine == null
                || channelName == null) {

            return;
        }

        try {

            ChannelMediaOptions options = new ChannelMediaOptions();

            options.clientRoleType =
                    Constants.CLIENT_ROLE_BROADCASTER;

            options.channelProfile =
                    Constants.CHANNEL_PROFILE_COMMUNICATION;

            options.publishCameraTrack = true;
            options.publishMicrophoneTrack = true;

            options.autoSubscribeAudio = true;
            options.autoSubscribeVideo = true;

            int result = rtcEngine.joinChannel(
                    token,
                    channelName,
                    localUid,
                    options
            );

            if (result < 0) {

                showAgoraError("Channel join failed");

                cleanupAndFinish();
            }

        } catch (Exception error) {

            showAgoraError("Channel join failed");

            cleanupAndFinish();
        }
    }

    private void showAgoraError(String message) {

        if (!isFinishing() && !cleanupStarted) {

            Toast.makeText(
                    this,
                    message,
                    Toast.LENGTH_SHORT
            ).show();
        }
    }

    private boolean checkPermissions() {

        for (String permission : PERMISSIONS) {

            if (ContextCompat.checkSelfPermission(
                    this,
                    permission
            ) != PackageManager.PERMISSION_GRANTED) {

                return false;
            }
        }

        return true;
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            @NonNull String[] permissions,
            @NonNull int[] grantResults
    ) {

        super.onRequestPermissionsResult(
                requestCode,
                permissions,
                grantResults
        );

        if (requestCode != PERM_REQ) {
            return;
        }

        boolean allGranted =
                grantResults.length == PERMISSIONS.length;

        if (allGranted) {

            for (int result : grantResults) {

                if (result != PackageManager.PERMISSION_GRANTED) {

                    allGranted = false;

                    break;
                }
            }
        }

        if (allGranted && checkPermissions()) {

            initAgora();

        } else {

            Toast.makeText(
                    this,
                    "Camera and microphone are required for calls",
                    Toast.LENGTH_SHORT
            ).show();

            cleanupAndFinish();
        }
    }

    @Override
    public void onConfigurationChanged(
            @NonNull Configuration newConfig
    ) {

        super.onConfigurationChanged(newConfig);
    }

    @Override
    protected void onDestroy() {

        cleanupAndFinish();

        super.onDestroy();
    }
}
