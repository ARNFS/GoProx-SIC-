
package com.example.goprox;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

public class SplashActivity extends AppCompatActivity {

    private FirebaseAuth mAuth;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable navigateRunnable = this::checkUserStatus;

    private boolean navigationStarted = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_splash);

        mAuth = FirebaseAuth.getInstance();
    }

    @Override
    protected void onStart() {
        super.onStart();

        if (!navigationStarted) {
            handler.removeCallbacks(navigateRunnable);
            handler.postDelayed(navigateRunnable, 1000);
        }
    }

    @Override
    protected void onStop() {
        handler.removeCallbacks(navigateRunnable);
        super.onStop();
    }

    private void checkUserStatus() {
        if (navigationStarted || isFinishing() || isDestroyed()) {
            return;
        }

        FirebaseUser currentUser = mAuth.getCurrentUser();

        if (currentUser == null) {
            navigateTo(MainActivity.class);
            return;
        }

        currentUser.reload().addOnCompleteListener(this, task -> {
            if (navigationStarted || isFinishing() || isDestroyed()) {
                return;
            }

            if (!task.isSuccessful()) {
                // Keep the authenticated user in the verification
                // flow so the app can retry refreshing the account.
                navigateTo(VerifyEmailActivity.class);
                return;
            }

            if (currentUser.isEmailVerified()) {
                FCMTokenManager.syncToken();
                navigateTo(HomeActivity.class);
            } else {
                navigateTo(VerifyEmailActivity.class);
            }
        });
    }

    private void navigateTo(Class<?> destination) {
        if (navigationStarted || isFinishing() || isDestroyed()) {
            return;
        }

        navigationStarted = true;
        handler.removeCallbacks(navigateRunnable);

        Intent intent = new Intent(this, destination);
        intent.setFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TASK
        );

        startActivity(intent);
        finish();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(navigateRunnable);
        super.onDestroy();
    }
}
