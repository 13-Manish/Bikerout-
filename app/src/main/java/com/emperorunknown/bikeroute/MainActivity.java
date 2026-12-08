package com.emperorunknown.bikeroute;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ActivityInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.Manifest;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
    private final int background = Color.rgb(10, 14, 20);
    private final int panel = Color.rgb(23, 30, 40);
    private final int blue = Color.rgb(0, 174, 255);
    private final int muted = Color.rgb(145, 160, 178);
    private final Handler handler = new Handler();
    private TextView clockView;
    private TextView dateView;
    private boolean navigationOnly = false;
    private int rotationMode = 0; // 0=landscape, 1=reverse landscape, 2=auto landscape
    private TextView speedView;
    private LocationManager locationManager;
    private static final int LOCATION_REQUEST = 41;
    private final LocationListener gpsListener = new LocationListener() {
        @Override public void onLocationChanged(Location location) {
            if (speedView != null && location.hasSpeed()) {
                int kmh = Math.round(location.getSpeed() * 3.6f);
                speedView.setText(String.valueOf(kmh));
            }
        }
        @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
        @Override public void onProviderEnabled(String provider) { }
        @Override public void onProviderDisabled(String provider) {
            if (speedView != null) speedView.setText("--");
        }
    };

    private final Runnable clockUpdater = new Runnable() {
        @Override public void run() {
            if (clockView != null) {
                Date now = new Date();
                clockView.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(now));
                dateView.setText(new SimpleDateFormat("EEE, dd MMM", Locale.getDefault()).format(now).toUpperCase(Locale.getDefault()));
                handler.postDelayed(this, 1000);
            }
        }
    };

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SharedPreferences prefs = getSharedPreferences("bikeroute", MODE_PRIVATE);
        navigationOnly = prefs.getBoolean("navigation_only", false);
        rotationMode = prefs.getInt("rotation_mode", 0);
        applyRotation();
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        showDashboard();
        locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, LOCATION_REQUEST);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        startGps();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == LOCATION_REQUEST && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) startGps();
        else if (requestCode == LOCATION_REQUEST && speedView != null) speedView.setText("GPS OFF");
    }

    private void startGps() {
        if (locationManager == null) return;
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;
        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, gpsListener);
        } catch (SecurityException ignored) { }
    }

    @Override protected void onPause() {
        if (locationManager != null) locationManager.removeUpdates(gpsListener);
        super.onPause();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(clockUpdater);
        super.onDestroy();
    }

    private void cycleRotation() {
        rotationMode = (rotationMode + 1) % 3;
        getSharedPreferences("bikeroute", MODE_PRIVATE).edit().putInt("rotation_mode", rotationMode).apply();
        applyRotation();
        String label = rotationMode == 0 ? "Landscape left" : rotationMode == 1 ? "Landscape right" : "Auto rotation";
        Toast.makeText(this, label, Toast.LENGTH_SHORT).show();
    }

    private void applyRotation() {
        if (rotationMode == 0) setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        else if (rotationMode == 1) setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE);
        else setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
    }

    private void setNavigationOnly(boolean value) {
        navigationOnly = value;
        getSharedPreferences("bikeroute", MODE_PRIVATE).edit()
                .putBoolean("navigation_only", value).apply();
        showDashboard();
    }

    private void showDashboard() {
        handler.removeCallbacks(clockUpdater);
        setContentView(buildDashboard());
        clockUpdater.run();
    }

    private View buildDashboard() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setPadding(dp(16), dp(12), dp(16), dp(12));
        root.setBackgroundColor(background);

        if (navigationOnly) {
            LinearLayout navPanel = panelColumn();
            LinearLayout toolbar = new LinearLayout(this);
            toolbar.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = text("BIKEROUTE", 19, Color.WHITE, true);
            toolbar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            addClock(toolbar);
            toolbar.addView(iconButton("↻", "Change screen rotation", new View.OnClickListener() {
                @Override public void onClick(View v) { cycleRotation(); }
            }), new LinearLayout.LayoutParams(dp(54), dp(54)));
            toolbar.addView(iconButton("▤", "Split screen", new View.OnClickListener() {
                @Override public void onClick(View v) { setNavigationOnly(false); }
            }), new LinearLayout.LayoutParams(dp(58), dp(54)));
            navPanel.addView(toolbar);
            addGap(navPanel, 10);
            navPanel.addView(mapPlaceholder(), new LinearLayout.LayoutParams(-1, 0, 1));
            root.addView(navPanel, new LinearLayout.LayoutParams(-1, -1));
            return root;
        }

        LinearLayout left = panelColumn();
        LinearLayout right = panelColumn();

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView brand = text("BIKEROUTE", 20, Color.WHITE, true);
        header.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        addClock(header);
        header.addView(iconButton("↻", "Change screen rotation", new View.OnClickListener() {
            @Override public void onClick(View v) { cycleRotation(); }
        }), new LinearLayout.LayoutParams(dp(54), dp(50)));
        left.addView(header);
        left.addView(speedometerView(), new LinearLayout.LayoutParams(-1, dp(105)));
        addGap(left, 10);
        left.addView(text("RIDE  •  CONNECT  •  EXPLORE", 10, blue, true));
        addGap(left, 20);

        left.addView(text("NOW PLAYING", 11, muted, true));
        addGap(left, 7);
        TextView musicIcon = text("♫", 42, blue, true);
        musicIcon.setGravity(Gravity.CENTER);
        left.addView(musicIcon, new LinearLayout.LayoutParams(-1, dp(58)));
        left.addView(text("Your music will appear here", 14, Color.WHITE, true));
        left.addView(text("Connect your phone to control playback", 10, muted, false));
        addGap(left, 18);
        left.addView(text("PHONE & NOTIFICATIONS", 11, muted, true));
        addGap(left, 5);
        left.addView(text("Waiting for phone connection", 12, Color.WHITE, false));
        left.addView(text("Calls and alerts will appear here", 10, muted, false));
        View spacer = new View(this);
        left.addView(spacer, new LinearLayout.LayoutParams(1, 0, 1));
        left.addView(text("DASHBOARD READY", 10, blue, true));

        LinearLayout navToolbar = new LinearLayout(this);
        navToolbar.setGravity(Gravity.CENTER_VERTICAL);
        navToolbar.addView(text("NAVIGATION", 18, Color.WHITE, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        navToolbar.addView(iconButton("⛶", "Navigation only", new View.OnClickListener() {
            @Override public void onClick(View v) { setNavigationOnly(true); }
        }), new LinearLayout.LayoutParams(dp(58), dp(48)));
        right.addView(navToolbar);
        addGap(right, 8);
        right.addView(mapPlaceholder(), new LinearLayout.LayoutParams(-1, 0, 1));
        addGap(right, 10);

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER);
        actions.addView(iconButton("⌖", "Maps", new View.OnClickListener() {
            @Override public void onClick(View v) { openMaps(); }
        }), weightedButton());
        actions.addView(iconButton("☎", "Phone", new View.OnClickListener() {
            @Override public void onClick(View v) { openPhone(); }
        }), weightedButton());
        actions.addView(iconButton("▦", "Apps", new View.OnClickListener() {
            @Override public void onClick(View v) { openApps(); }
        }), weightedButton());
        right.addView(actions);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 0.9f);
        lp.setMargins(0, 0, dp(10), 0);
        root.addView(left, lp);
        root.addView(right, new LinearLayout.LayoutParams(0, -1, 1.1f));
        return root;
    }

    private void addClock(LinearLayout parent) {
        LinearLayout clock = new LinearLayout(this);
        clock.setOrientation(LinearLayout.VERTICAL);
        clock.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        clockView = text("--:--", 21, Color.WHITE, true);
        clockView.setGravity(Gravity.RIGHT);
        dateView = text("--", 9, muted, true);
        dateView.setGravity(Gravity.RIGHT);
        clock.addView(clockView);
        clock.addView(dateView);
        parent.addView(clock, new LinearLayout.LayoutParams(-2, -2));
    }

    private View speedometerView() {
        LinearLayout speedPanel = new LinearLayout(this);
        speedPanel.setOrientation(LinearLayout.VERTICAL);
        speedPanel.setGravity(Gravity.CENTER);
        speedPanel.setBackgroundColor(Color.rgb(12, 39, 57));
        speedPanel.addView(text("GPS SPEED  •  KM/H", 10, blue, true));
        speedView = text("--",  fortyEight(), Color.WHITE, true);
        speedPanel.addView(speedView);
        return speedPanel;
    }

    private int fortyEight() { return 48; }

    private TextView mapPlaceholder() {
        TextView map = text("⌖\n\nYour route will appear here\n\nOpen Maps to start navigation", 15, muted, true);
        map.setGravity(Gravity.CENTER);
        map.setBackgroundColor(Color.rgb(16, 24, 34));
        return map;
    }

    private LinearLayout panelColumn() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        box.setBackgroundColor(panel);
        return box;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private TextView iconButton(String symbol, String description, View.OnClickListener listener) {
        TextView button = text(symbol, 25, Color.WHITE, true);
        button.setGravity(Gravity.CENTER);
        button.setBackgroundColor(Color.rgb(0, 105, 170));
        button.setContentDescription(description);
        button.setFocusable(true);
        button.setClickable(true);
        button.setOnClickListener(listener);
        return button;
    }

    private LinearLayout.LayoutParams weightedButton() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(52), 1);
        p.setMargins(dp(4), 0, dp(4), 0);
        return p;
    }

    private void addGap(LinearLayout box, int height) {
        box.addView(new View(this), new LinearLayout.LayoutParams(1, dp(height)));
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void openMaps() {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q="));
        try { startActivity(intent); }
        catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No maps app found", Toast.LENGTH_SHORT).show();
        }
    }

    private void openPhone() {
        Intent intent = new Intent(Intent.ACTION_DIAL);
        try { startActivity(intent); }
        catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No phone app found", Toast.LENGTH_SHORT).show();
        }
    }

    private void openApps() {
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_HOME);
        try { startActivity(intent); }
        catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Launcher unavailable", Toast.LENGTH_SHORT).show();
        }
    }
}