
package com.example.goprox;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

public class VerifyEmailActivity extends BaseActivity {

    private static final long AUTO_CHECK_INTERVAL_MS = 5000L;

    private Button btnResend;
    private Button btnCheck;
    private Button btnLogout;

    private TextView tvInfo;
    private TextView tvEmail;

    private ProgressBar pbLoading;

    private FirebaseAuth mAuth;
    private FirebaseUser user;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private Runnable autoCheckRunnable;

    private boolean isActivityStarted = false;
    private boolean reloadInProgress = false;
    private boolean manualActionInProgress = false;
    private boolean navigationStarted = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_verify_email);

        btnResend = findViewById(R.id.btnResend);
        btnCheck = findViewById(R.id.btnCheck);
        btnLogout = findViewById(R.id.btnLogout);

        tvInfo = findViewById(R.id.tvInfo);
        tvEmail = findViewById(R.id.tvEmail);

        pbLoading = findViewById(R.id.pbLoading);

        if (btnResend == null
                || btnCheck == null
                || btnLogout == null
                || tvInfo == null
                || tvEmail == null
                || pbLoading == null) {

            Toast.makeText(
                    this,
                    "Unable to initialize email verification screen.",
                    Toast.LENGTH_LONG
            ).show();

            finish();
            return;
        }

        mAuth = FirebaseAuth.getInstance();
        user = mAuth.getCurrentUser();

        if (user == null) {
            goToLogin();
            return;
        }

        String email = user.getEmail();

        tvEmail.setText(
                email != null && !email.trim().isEmpty()
                        ? email
                        : "Email unavailable"
        );

        btnResend.setOnClickListener(v -> resendVerificationEmail());
        btnCheck.setOnClickListener(v -> checkEmailVerified());
        btnLogout.setOnClickListener(v -> logout());

        pbLoading.setVisibility(View.GONE);
    }

    @Override
    protected void onStart() {
        super.onStart();

        isActivityStarted = true;

        if (!navigationStarted && user != null) {
            startAutoCheck();
        }
    }

    @Override
    protected void onStop() {
        isActivityStarted = false;
        stopAutoCheck();

        super.onStop();
    }

    private void startAutoCheck() {
        stopAutoCheck();

        autoCheckRunnable = new Runnable() {
            @Override
            public void run() {
                if (!isActivityStarted
                        || navigationStarted
                        || user == null) {
                    return;
                }

                if (reloadInProgress || manualActionInProgress) {
                    scheduleNextAutoCheck();
                    return;
                }

                FirebaseUser currentUser = mAuth.getCurrentUser();

                if (currentUser == null) {
                    goToLogin();
                    return;
                }

                reloadInProgress = true;

                currentUser.reload().addOnCompleteListener(task -> {
                    reloadInProgress = false;

                    if (!isActivityStarted || navigationStarted) {
                        return;
                    }

                    if (!task.isSuccessful()) {
                        tvInfo.setText(
                                "Unable to check verification status. "
                                        + "Will try again automatically."
                        );

                        scheduleNextAutoCheck();
                        return;
                    }

                    user = mAuth.getCurrentUser();

                    if (user == null) {
                        goToLogin();
                        return;
                    }

                    if (user.isEmailVerified()) {
                        goToHome();
                    } else {
                        scheduleNextAutoCheck();
                    }
                });
            }
        };

        scheduleNextAutoCheck();
    }

    private void scheduleNextAutoCheck() {
        if (!isActivityStarted
                || navigationStarted
                || autoCheckRunnable == null) {
            return;
        }

        handler.removeCallbacks(autoCheckRunnable);

        handler.postDelayed(
                autoCheckRunnable,
                AUTO_CHECK_INTERVAL_MS
        );
    }

    private void stopAutoCheck() {
        if (autoCheckRunnable != null) {
            handler.removeCallbacks(autoCheckRunnable);
        }
    }

    private void resendVerificationEmail() {
        if (!canPerformManualAction()) {
            return;
        }

        FirebaseUser currentUser = mAuth.getCurrentUser();

        if (currentUser == null) {
            goToLogin();
            return;
        }

        user = currentUser;

        setManualActionInProgress(true);

        user.sendEmailVerification().addOnCompleteListener(task -> {
            setManualActionInProgress(false);

            if (!isActivityStarted || navigationStarted) {
                return;
            }

            if (task.isSuccessful()) {
                tvInfo.setText(
                        "Verification email sent. "
                                + "Check your inbox and follow the link."
                );

                Toast.makeText(
                        this,
                        "Verification email sent.",
                        Toast.LENGTH_LONG
                ).show();

            } else {
                tvInfo.setText(
                        "Unable to send the verification email. "
                                + "Please try again later."
                );

                Toast.makeText(
                        this,
                        "Could not send verification email.",
                        Toast.LENGTH_LONG
                ).show();
            }
        });
    }

    private void checkEmailVerified() {
        if (!canPerformManualAction()) {
            return;
        }

        FirebaseUser currentUser = mAuth.getCurrentUser();

        if (currentUser == null) {
            goToLogin();
            return;
        }

        user = currentUser;

        reloadInProgress = true;
        setManualActionInProgress(true);

        user.reload().addOnCompleteListener(task -> {
            reloadInProgress = false;
            setManualActionInProgress(false);

            if (!isActivityStarted || navigationStarted) {
                return;
            }

            if (!task.isSuccessful()) {
                tvInfo.setText(
                        "Unable to check your email verification status. "
                                + "Please check your connection and try again."
                );

                Toast.makeText(
                        this,
                        "Verification status could not be checked.",
                        Toast.LENGTH_LONG
                ).show();

                return;
            }

            user = mAuth.getCurrentUser();

            if (user == null) {
                goToLogin();
                return;
            }

            if (user.isEmailVerified()) {
                goToHome();
            } else {
                tvInfo.setText(
                        "Your email is not verified yet. "
                                + "Please check your inbox and follow the verification link."
                );

                Toast.makeText(
                        this,
                        "Email not verified yet.",
                        Toast.LENGTH_SHORT
                ).show();
            }
        });
    }

    private boolean canPerformManualAction() {
        return isActivityStarted
                && !navigationStarted
                && !manualActionInProgress
                && !reloadInProgress;
    }

    private void setManualActionInProgress(boolean inProgress) {
        manualActionInProgress = inProgress;

        if (!isActivityStarted || isFinishing() || isDestroyed()) {
            return;
        }

        pbLoading.setVisibility(
                inProgress ? View.VISIBLE : View.GONE
        );

        btnResend.setEnabled(!inProgress);
        btnCheck.setEnabled(!inProgress);
        btnLogout.setEnabled(!inProgress);
    }

    private void logout() {
        if (navigationStarted) {
            return;
        }

        stopAutoCheck();

        mAuth.signOut();

        goToLogin();
    }

    private void goToHome() {
        if (navigationStarted || isFinishing() || isDestroyed()) {
            return;
        }

        FirebaseUser currentUser = mAuth.getCurrentUser();

        if (currentUser == null || !currentUser.isEmailVerified()) {
            return;
        }

        navigationStarted = true;
        stopAutoCheck();

        FCMTokenManager.syncToken();

        Intent intent = new Intent(this, HomeActivity.class);

        intent.setFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TASK
        );

        startActivity(intent);
        finish();
    }

    private void goToLogin() {
        if (navigationStarted || isFinishing() || isDestroyed()) {
            return;
        }

        navigationStarted = true;
        stopAutoCheck();

        Intent intent = new Intent(this, LoginActivity.class);

        intent.setFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TASK
        );

        startActivity(intent);
        finish();
    }

    @Override
    protected void onDestroy() {
        stopAutoCheck();
        handler.removeCallbacksAndMessages(null);

        super.onDestroy();
    }
}
