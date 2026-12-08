package com.emperorunknown.bikeroute;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.media.MediaMetadata;
import android.provider.Settings;
import android.media.session.PlaybackState;
import android.media.session.MediaSessionManager;
import android.media.session.MediaController;
import android.graphics.Color;
import android.graphics.Typeface;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.maplibre.android.MapLibre;
import org.maplibre.android.camera.CameraPosition;
import org.maplibre.android.geometry.LatLng;
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.MapView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final String MAP_STYLE = "https://tiles.openfreemap.org/styles/liberty";
    private final int background = Color.rgb(10, 14, 20);
    private final int panel = Color.rgb(23, 30, 40);
    private final int blue = Color.rgb(0, 174, 255);
    private final int muted = Color.rgb(145, 160, 178);
    private final Handler handler = new Handler();

    private TextView clockView;
    private TextView dateView;
    private TextView speedView;
    private TextView trackTitleView;
    private TextView trackArtistView;
    private TextView notificationTitleView;
    private TextView notificationBodyView;
    private MediaController activeMediaController;
    private static final int MUSIC_REFRESH_MS = 3000;
    private boolean navigationOnly = false;
    private int rotationMode = 0;
    private LocationManager locationManager;
    private MapView mapView;
    private MapLibreMap map;
    private Location lastLocation;
    private boolean mapCameraInitialized = false;
    private static final int LOCATION_REQUEST = 41;

    private final LocationListener gpsListener = new LocationListener() {
        @Override public void onLocationChanged(Location location) {
            lastLocation = location;
            if (speedView != null) {
                if (location.hasSpeed()) {
                    speedView.setText(String.valueOf(Math.round(location.getSpeed() * 3.6f)));
                } else {
                    speedView.setText("--");
                }
            }
            if (map != null && !mapCameraInitialized) {
                centerMapOn(location, 15.0);
                mapCameraInitialized = true;
            }
        }
        @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
        @Override public void onProviderEnabled(String provider) { }
        @Override public void onProviderDisabled(String provider) {
            if (speedView != null) speedView.setText("GPS OFF");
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

        MapLibre.getInstance(this);
        mapView = new MapView(this);
        mapView.onCreate(savedInstanceState);
        mapView.getMapAsync(mapLibreMap -> {
            map = mapLibreMap;
            map.setStyle(MAP_STYLE);
            map.setCameraPosition(new CameraPosition.Builder()
                    .target(new LatLng(22.5, 79.0))
                    .zoom(4.2)
                    .build());
            if (lastLocation != null) {
                centerMapOn(lastLocation, 15.0);
                mapCameraInitialized = true;
            }
        });

        showDashboard();
        locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, LOCATION_REQUEST);
        }
    }

    @Override protected void onStart() {
        super.onStart();
        if (mapView != null) mapView.onStart();
    }

    @Override protected void onResume() {
        super.onResume();
        if (mapView != null) mapView.onResume();
        startGps();
        refreshMusic();
        refreshNotifications();
        handler.postDelayed(musicRefresher, MUSIC_REFRESH_MS);
    }

    @Override protected void onPause() {
        handler.removeCallbacks(musicRefresher);
        if (locationManager != null) locationManager.removeUpdates(gpsListener);
        if (mapView != null) mapView.onPause();
        super.onPause();
    }

    @Override protected void onStop() {
        if (mapView != null) mapView.onStop();
        super.onStop();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(clockUpdater);
        if (mapView != null) mapView.onDestroy();
        super.onDestroy();
    }

    @Override public void onLowMemory() {
        super.onLowMemory();
        if (mapView != null) mapView.onLowMemory();
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (mapView != null) mapView.onSaveInstanceState(outState);
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == LOCATION_REQUEST && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startGps();
        } else if (requestCode == LOCATION_REQUEST && speedView != null) {
            speedView.setText("GPS OFF");
        }
    }

    private void startGps() {
        if (locationManager == null) return;
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;
        try {
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, gpsListener);
                Location recent = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
                if (recent != null) gpsListener.onLocationChanged(recent);
            } else {
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 3000L, 0f, gpsListener);
            }
        } catch (SecurityException ignored) { }
    }

    private void centerMapOn(Location location, double zoom) {
        if (map == null || location == null) return;
        map.setCameraPosition(new CameraPosition.Builder()
                .target(new LatLng(location.getLatitude(), location.getLongitude()))
                .zoom(zoom)
                .build());
    }

    private void recenterMap() {
        if (lastLocation != null) {
            centerMapOn(lastLocation, 15.0);
        } else {
            Toast.makeText(this, "Waiting for GPS location", Toast.LENGTH_SHORT).show();
        }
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
        getSharedPreferences("bikeroute", MODE_PRIVATE).edit().putBoolean("navigation_only", value).apply();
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
            toolbar.addView(text("BIKEROUTE", 19, Color.WHITE, true), new LinearLayout.LayoutParams(0, -2, 1));
            addClock(toolbar);
            toolbar.addView(iconButton("↻", "Change screen rotation", v -> cycleRotation()), new LinearLayout.LayoutParams(dp(54), dp(54)));
            toolbar.addView(iconButton("◎", "Recenter map on GPS", v -> recenterMap()), new LinearLayout.LayoutParams(dp(54), dp(54)));
            toolbar.addView(iconButton("▤", "Split screen", v -> setNavigationOnly(false)), new LinearLayout.LayoutParams(dp(58), dp(54)));
            navPanel.addView(toolbar);
            addGap(navPanel, 10);
            navPanel.addView(mapContainer(), new LinearLayout.LayoutParams(-1, 0, 1));
            root.addView(navPanel, new LinearLayout.LayoutParams(-1, -1));
            return root;
        }

        LinearLayout left = panelColumn();
        LinearLayout right = panelColumn();

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(text("BIKEROUTE", 20, Color.WHITE, true), new LinearLayout.LayoutParams(0, -2, 1));
        addClock(header);
        header.addView(iconButton("↻", "Change screen rotation", v -> cycleRotation()), new LinearLayout.LayoutParams(dp(54), dp(50)));
        left.addView(header);
        left.addView(speedometerView(), new LinearLayout.LayoutParams(-1, dp(105)));
        addGap(left, 10);
        left.addView(text("RIDE  •  CONNECT  •  EXPLORE", 10, blue, true));
        addGap(left, 20);
        left.addView(musicPanel(), new LinearLayout.LayoutParams(-1, dp(190)));
        addGap(left, 18);
        left.addView(text("PHONE & NOTIFICATIONS", 11, muted, true));
        addGap(left, 5);
        LinearLayout alerts = new LinearLayout(this);
        alerts.setOrientation(LinearLayout.VERTICAL);
        alerts.setPadding(dp(10), dp(8), dp(10), dp(8));
        alerts.setBackgroundColor(Color.rgb(17, 24, 33));
        notificationTitleView = text("No notifications yet", 13, Color.WHITE, true);
        notificationBodyView = text("Phone alerts will appear here", 11, muted, false);
        notificationTitleView.setMaxLines(1);
        notificationBodyView.setMaxLines(2);
        alerts.addView(notificationTitleView);
        alerts.addView(notificationBodyView);
        TextView notificationAccess = text("ENABLE NOTIFICATION ACCESS", 9, blue, true);
        notificationAccess.setPadding(0, dp(6), 0, 0);
        notificationAccess.setOnClickListener(v -> openNotificationAccess());
        alerts.addView(notificationAccess);
        left.addView(alerts, new LinearLayout.LayoutParams(-1, dp(82)));
        View spacer = new View(this);
        left.addView(spacer, new LinearLayout.LayoutParams(1, 0, 1));
        left.addView(text("DASHBOARD READY", 10, blue, true));

        LinearLayout navToolbar = new LinearLayout(this);
        navToolbar.setGravity(Gravity.CENTER_VERTICAL);
        navToolbar.addView(text("LIVE MAP", 18, Color.WHITE, true), new LinearLayout.LayoutParams(0, -2, 1));
        navToolbar.addView(iconButton("◎", "Recenter map on GPS", v -> recenterMap()), new LinearLayout.LayoutParams(dp(54), dp(48)));
        navToolbar.addView(iconButton("⛶", "Navigation only", v -> setNavigationOnly(true)), new LinearLayout.LayoutParams(dp(58), dp(48)));
        right.addView(navToolbar);
        addGap(right, 8);
        right.addView(mapContainer(), new LinearLayout.LayoutParams(-1, 0, 1));
        addGap(right, 10);

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER);
        actions.addView(iconButton("⌖", "Map view", v -> recenterMap()), weightedButton());
        actions.addView(iconButton("☎", "Phone dialer", v -> openPhone()), weightedButton());
        actions.addView(iconButton("▦", "Apps", v -> openApps()), weightedButton());
        right.addView(actions);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 0.9f);
        lp.setMargins(0, 0, dp(10), 0);
        root.addView(left, lp);
        root.addView(right, new LinearLayout.LayoutParams(0, -1, 1.1f));
        return root;
    }


    private final Runnable musicRefresher = new Runnable() {
        @Override public void run() {
            refreshMusic();
            refreshNotifications();
            if (!isFinishing()) handler.postDelayed(this, MUSIC_REFRESH_MS);
        }
    };

    private View musicPanel() {
        LinearLayout music = new LinearLayout(this);
        music.setOrientation(LinearLayout.VERTICAL);
        music.setPadding(dp(10), dp(9), dp(10), dp(9));
        music.setBackgroundColor(Color.rgb(12, 39, 57));
        music.addView(text("NOW PLAYING", 10, blue, true));
        trackTitleView = text("No active music", 15, Color.WHITE, true);
        trackArtistView = text("Allow notification access to connect", 10, muted, false);
        trackTitleView.setMaxLines(1);
        trackArtistView.setMaxLines(1);
        music.addView(trackTitleView);
        music.addView(trackArtistView);
        LinearLayout controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER);
        controls.addView(iconButton("⏮", "Previous track", v -> sendMediaCommand(0)), weightedButton());
        controls.addView(iconButton("▶", "Play or pause", v -> sendMediaCommand(1)), weightedButton());
        controls.addView(iconButton("⏭", "Next track", v -> sendMediaCommand(2)), weightedButton());
        music.addView(controls, new LinearLayout.LayoutParams(-1, dp(48)));
        TextView access = text("CONNECT MUSIC", 10, blue, true);
        access.setGravity(Gravity.CENTER);
        access.setPadding(0, dp(5), 0, 0);
        access.setOnClickListener(v -> openNotificationAccess());
        music.addView(access);
        return music;
    }

    private void openNotificationAccess() {
        try {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Open Android Notification Access settings", Toast.LENGTH_SHORT).show();
        }
    }

    private void refreshMusic() {
        try {
            MediaSessionManager manager = (MediaSessionManager) getSystemService(MEDIA_SESSION_SERVICE);
            if (manager == null) return;
            java.util.List<MediaController> sessions = manager.getActiveSessions(
                    new ComponentName(this, MediaAccessService.class));
            activeMediaController = null;
            for (MediaController controller : sessions) {
                PlaybackState state = controller.getPlaybackState();
                if (state != null && state.getState() != PlaybackState.STATE_NONE
                        && state.getState() != PlaybackState.STATE_STOPPED) {
                    activeMediaController = controller;
                    break;
                }
            }
            if (activeMediaController == null && !sessions.isEmpty()) activeMediaController = sessions.get(0);
            if (trackTitleView == null || trackArtistView == null) return;
            if (activeMediaController == null) {
                trackTitleView.setText("No active music");
                trackArtistView.setText("Start music on your phone");
                return;
            }
            MediaMetadata metadata = activeMediaController.getMetadata();
            if (metadata != null) {
                String title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE);
                String artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST);
                trackTitleView.setText(title == null || title.isEmpty() ? "Unknown track" : title);
                trackArtistView.setText(artist == null || artist.isEmpty() ? "Music playing" : artist);
            } else {
                trackTitleView.setText("Music session connected");
                trackArtistView.setText("Track details unavailable");
            }
        } catch (SecurityException denied) {
            if (trackTitleView != null) {
                trackTitleView.setText("Notification access needed");
                trackArtistView.setText("Tap CONNECT MUSIC below");
            }
        }
    }

    private void refreshNotifications() {
        if (notificationTitleView == null || notificationBodyView == null) return;
        String[] latest = MediaAccessService.getLatestNotification();
        notificationTitleView.setText(latest[0]);
        notificationBodyView.setText(latest[1]);
    }

    private void sendMediaCommand(int command) {
        if (activeMediaController == null) {
            refreshMusic();
        }
        if (activeMediaController == null) {
            openNotificationAccess();
            Toast.makeText(this, "Enable BikeRoute notification access first", Toast.LENGTH_LONG).show();
            return;
        }
        MediaController.TransportControls controls = activeMediaController.getTransportControls();
        if (command == 0) controls.skipToPrevious();
        else if (command == 2) controls.skipToNext();
        else {
            PlaybackState state = activeMediaController.getPlaybackState();
            if (state != null && state.getState() == PlaybackState.STATE_PLAYING) controls.pause();
            else controls.play();
        }
        handler.postDelayed(musicRefresher, 500);
    }

    private View mapContainer() {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(Color.rgb(16, 24, 34));
        if (mapView != null) {
            ViewGroup parent = (ViewGroup) mapView.getParent();
            if (parent != null) parent.removeView(mapView);
            frame.addView(mapView, new FrameLayout.LayoutParams(-1, -1));
        }
        TextView attribution = text("© OpenStreetMap contributors  •  OpenFreeMap", 9, Color.WHITE, true);
        attribution.setBackgroundColor(Color.argb(150, 12, 18, 26));
        attribution.setPadding(dp(8), dp(4), dp(8), dp(4));
        FrameLayout.LayoutParams attributionParams = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.LEFT);
        frame.addView(attribution, attributionParams);
        return frame;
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
        speedView = text("--", 48, Color.WHITE, true);
        speedPanel.addView(speedView);
        return speedPanel;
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

    private void openPhone() {
        try {
            startActivity(new Intent(Intent.ACTION_DIAL));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Phone app unavailable", Toast.LENGTH_SHORT).show();
        }
    }

    private void openApps() {
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_HOME);
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Launcher unavailable", Toast.LENGTH_SHORT).show();
        }
    }
}