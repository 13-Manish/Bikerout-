package com.emperorunknown.bikeroute;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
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
import android.graphics.Bitmap;
import android.widget.ImageView;
import android.widget.EditText;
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
import android.widget.ScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.maplibre.android.MapLibre;
import org.maplibre.android.camera.CameraPosition;
import org.maplibre.android.geometry.LatLng;
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.MapView;
import org.maplibre.android.maps.Style;
import org.maplibre.android.style.layers.LineLayer;
import org.maplibre.android.style.layers.PropertyFactory;
import org.maplibre.android.style.sources.GeoJsonSource;
import org.maplibre.geojson.Feature;
import org.maplibre.geojson.LineString;
import org.maplibre.geojson.Point;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.List;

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
    private TextView navigationSpeedView;
    private TextView trackTitleView;
    private TextView trackArtistView;
    private ImageView trackArtworkView;
    private TextView notificationTitleView;
    private TextView notificationBodyView;
    private TextView phoneLinkStatusView;
    private TextView tripDistanceView, tripTimeView, tripAverageView, tripMaxView;
    private Location previousTripLocation;
    private double tripDistanceMeters = 0;
    private float tripMaxSpeedKmh = 0;
    private long tripDurationMillis = 0;
    private long previousTripLocationTime = 0;
    private MediaController activeMediaController;
    private static final int MUSIC_REFRESH_MS = 3000;
    private boolean navigationOnly = false;
    private int screenMode = 0; // 0 split dashboard, 1 full navigation, 2 app launcher
    private int rotationMode = 0;
    private LocationManager locationManager;
    private MapView mapView;
    private MapLibreMap map;
    private NavigationService.Route activeRoute;
    private int activeManeuverIndex = 0;
    private TextView navigationStatusView;
    private boolean routeRequestPending = false;
    private String activeDestinationQuery;
    private long lastRerouteAttemptMillis = 0L;
    private Location lastLocation;
    private boolean mapCameraInitialized = false;
    private static final int LOCATION_REQUEST = 41;

    private final LocationListener gpsListener = new LocationListener() {
        @Override public void onLocationChanged(Location location) {
            updateRideStats(location);
            lastLocation = location;
            maybeReroute(location);
            updateNavigationInstruction(location);
            boolean usableSpeed = location.hasSpeed()
                    && (!location.hasAccuracy() || location.getAccuracy() <= 50f)
                    && !Float.isNaN(location.getSpeed()) && !Float.isInfinite(location.getSpeed())
                    && location.getSpeed() >= 0f && location.getSpeed() <= 70f;
            String speedLabel = usableSpeed ? Math.round(location.getSpeed() * 3.6f) + " km/h" : "-- km/h";
            if (speedView != null) speedView.setText(usableSpeed ? String.valueOf(Math.round(location.getSpeed() * 3.6f)) : "--");
            if (navigationSpeedView != null) navigationSpeedView.setText("GPS  " + speedLabel);
            if (map != null && !mapCameraInitialized) {
                centerMapOn(location, 15.0);
                mapCameraInitialized = true;
            } else if (map != null && activeRoute != null
                    && location.hasAccuracy() && location.getAccuracy() <= 35f) {
                // Keep the live motorcycle route centered on the rider and aligned to GPS heading.
                double bearing = location.hasBearing() ? location.getBearing() : 0.0;
                CameraPosition followPosition = new CameraPosition.Builder()
                        .target(new LatLng(location.getLatitude(), location.getLongitude()))
                        .zoom(16.0)
                        .bearing(bearing)
                        .tilt(42.0)
                        .build();
                map.animateCamera(org.maplibre.android.camera.CameraUpdateFactory
                        .newCameraPosition(followPosition), 650);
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
                refreshRideStats();
            }
        }
    };

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SharedPreferences prefs = getSharedPreferences("bikeroute", MODE_PRIVATE);
        navigationOnly = prefs.getBoolean("navigation_only", false);
        rotationMode = prefs.getInt("rotation_mode", 0);
        screenMode = Math.max(0, Math.min(2, prefs.getInt("screen_mode", 0)));
        applyRotation();

        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);

        MapLibre.getInstance(this);
        mapView = new MapView(this);
        mapView.onCreate(savedInstanceState);
        mapView.getMapAsync(mapLibreMap -> {
            map = mapLibreMap;
            map.setStyle(MAP_STYLE, style -> {
                if (activeRoute != null) drawRoute(style, activeRoute);
            });
            map.setCameraPosition(new CameraPosition.Builder()
                    .target(new LatLng(22.5, 79.0))
                    .zoom(4.2)
                    .build());
            if (lastLocation != null) {
                centerMapOn(lastLocation, 15.0);
                mapCameraInitialized = true;
            }
        });

        loadRideStats();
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
        refreshPhoneLink();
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

    private void setScreenMode(int mode) {
        screenMode = Math.max(0, Math.min(2, mode));
        getSharedPreferences("bikeroute", MODE_PRIVATE).edit()
                .putInt("screen_mode", screenMode).apply();
        showDashboard();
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
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(9), dp(12), dp(8));
        root.setBackgroundColor(background);
        root.setClipToPadding(false);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView brand = text("BIKEROUTE", 19, Color.WHITE, true);
        header.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        addClock(header);
        header.addView(iconButton("↻", "Change screen rotation", v -> cycleRotation()),
                new LinearLayout.LayoutParams(dp(48), dp(44)));
        root.addView(header, new LinearLayout.LayoutParams(-1, dp(46)));

        if (screenMode == 2) {
            root.addView(text("YOUR RIDE APPS", 10, blue, true));
            LinearLayout grid = new LinearLayout(this);
            grid.setOrientation(LinearLayout.VERTICAL);
            grid.setGravity(Gravity.CENTER);
            String[][] apps = {
                {"◉", "Maps", "com.google.android.apps.maps"},
                {"✉", "Messages", "com.google.android.apps.messaging"},
                {"▤", "News", "com.google.android.apps.magazines"},
                {"☎", "Phone", "com.google.android.dialer"},
                {"⚙", "Settings", "com.android.settings"},
                {"☀", "Weather", "com.google.android.googlequicksearchbox"},
                {"●", "WhatsApp", "com.whatsapp"},
                {"♫", "Music", "com.google.android.music"}
            };
            for (int row = 0; row < 2; row++) {
                LinearLayout line = new LinearLayout(this);
                line.setGravity(Gravity.CENTER);
                for (int col = 0; col < 4; col++) {
                    String[] app = apps[row * 4 + col];
                    LinearLayout tile = new LinearLayout(this);
                    tile.setOrientation(LinearLayout.VERTICAL);
                    tile.setGravity(Gravity.CENTER);
                    tile.setBackground(cardBackground(Color.rgb(28, 39, 52), 18));
                    tile.setElevation(dp(3));
                    tile.addView(text(app[0], 31, blue, true));
                    TextView name = text(app[1], 11, Color.WHITE, true);
                    name.setGravity(Gravity.CENTER);
                    tile.addView(name);
                    tile.setOnClickListener(v -> launchPackage(app[2], app[1]));
                    LinearLayout.LayoutParams tileLp = new LinearLayout.LayoutParams(0, dp(112), 1);
                    tileLp.setMargins(dp(6), dp(7), dp(6), dp(7));
                    line.addView(tile, tileLp);
                }
                grid.addView(line, new LinearLayout.LayoutParams(-1, dp(126)));
            }
            root.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
        } else if (screenMode == 1) {
            LinearLayout search = new LinearLayout(this);
            search.setGravity(Gravity.CENTER_VERTICAL);
            search.setPadding(dp(12), 0, dp(12), 0);
            search.setBackgroundColor(Color.rgb(31, 43, 56));
            TextView searchText = text("⌕   Search destination", 15, Color.WHITE, false);
            search.addView(searchText, new LinearLayout.LayoutParams(0, dp(46), 1));
            TextView searchGo = text("GO", 12, blue, true);
            search.addView(searchGo);
            search.setOnClickListener(v -> openMapSearch());
            LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(-1, dp(46));
            searchLp.setMargins(0, dp(5), 0, dp(7));
            root.addView(search, searchLp);
            navigationStatusView = text("Search a destination to plan a motorcycle route", 12, Color.WHITE, true);
            navigationStatusView.setPadding(dp(10), dp(7), dp(10), dp(7));
            navigationStatusView.setBackgroundColor(Color.rgb(17, 29, 41));
            root.addView(navigationStatusView, new LinearLayout.LayoutParams(-1, dp(36)));
            FrameLayout mapFrame = new FrameLayout(this);
            mapFrame.addView(mapContainer(), new FrameLayout.LayoutParams(-1, -1));
            navigationSpeedView = text("GPS  " + (lastLocation == null || !lastLocation.hasSpeed() ? "-- km/h" :
                    Math.round(lastLocation.getSpeed() * 3.6f) + " km/h"), 15, Color.WHITE, true);
            TextView speedOverlay = navigationSpeedView;
            speedOverlay.setBackgroundColor(Color.argb(210, 10, 20, 30));
            speedOverlay.setPadding(dp(12), dp(8), dp(12), dp(8));
            FrameLayout.LayoutParams speedLp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.LEFT);
            speedLp.setMargins(dp(12), dp(12), 0, 0);
            mapFrame.addView(speedOverlay, speedLp);
            root.addView(mapFrame, new LinearLayout.LayoutParams(-1, 0, 1));
        } else {
            LinearLayout body = new LinearLayout(this);
            body.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout left = panelColumn();
            LinearLayout right = panelColumn();
            left.addView(speedometerView(), new LinearLayout.LayoutParams(-1, dp(100)));
            addGap(left, 9);
            left.addView(musicPanel(), new LinearLayout.LayoutParams(-1, dp(190)));
            addGap(left, 8);
            left.addView(text("PHONE CONNECTION & ALERTS", 10, muted, true));
            LinearLayout alerts = new LinearLayout(this);
            alerts.setOrientation(LinearLayout.VERTICAL);
            alerts.setPadding(dp(10), dp(8), dp(10), dp(8));
            alerts.setBackground(cardBackground(Color.rgb(17, 24, 33), 16));
            phoneLinkStatusView = text("Checking paired iQOO phone…", 10, blue, true);
            alerts.addView(phoneLinkStatusView);
            notificationTitleView = text("No notifications yet", 13, Color.WHITE, true);
            notificationBodyView = text("Phone alerts will appear here", 11, muted, false);
            notificationTitleView.setMaxLines(1);
            notificationBodyView.setMaxLines(2);
            alerts.addView(notificationTitleView);
            alerts.addView(notificationBodyView);
            LinearLayout actions = new LinearLayout(this);
            actions.setGravity(Gravity.CENTER_VERTICAL);
            TextView access = text("NOTIFICATION ACCESS", 9, blue, true);
            access.setPadding(0, dp(5), 0, 0);
            access.setOnClickListener(v -> openNotificationAccess());
            actions.addView(access, new LinearLayout.LayoutParams(0, -2, 1));
            TextView pair = text("PAIR iQOO", 9, blue, true);
            pair.setPadding(dp(6), dp(5), 0, 0);
            pair.setOnClickListener(v -> openBluetoothSettings());
            actions.addView(pair);
            TextView androidAuto = text("CONNECT ANDROID AUTO", 9, blue, true);
            androidAuto.setPadding(dp(10), dp(5), 0, 0);
            androidAuto.setOnClickListener(v -> openAndroidAutoReceiver());
            actions.addView(androidAuto);
            alerts.addView(actions);
            left.addView(alerts, new LinearLayout.LayoutParams(-1, dp(88)));
            addGap(left, 8);
            left.addView(rideStatsPanel(), new LinearLayout.LayoutParams(-1, dp(102)));
            left.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
            left.addView(text("RIDE  •  CONNECT  •  EXPLORE", 9, blue, true));

            LinearLayout mapHeader = new LinearLayout(this);
            mapHeader.setGravity(Gravity.CENTER_VERTICAL);
            String mapHeading = activeRoute == null ? "LIVE NAVIGATION"
                    : String.format(Locale.getDefault(), "%s  •  %.1f km  •  %.0f min",
                            activeRoute.destination, activeRoute.distanceKm, activeRoute.durationMinutes);
            navigationStatusView = text(mapHeading, 13, Color.WHITE, true);
            navigationStatusView.setMaxLines(1);
            mapHeader.addView(navigationStatusView, new LinearLayout.LayoutParams(0, -2, 1));
            mapHeader.addView(iconButton("⌕", "Search motorcycle destination", v -> openMapSearch()),
                    new LinearLayout.LayoutParams(dp(48), dp(42)));
            mapHeader.addView(iconButton("◎", "Recenter map", v -> recenterMap()),
                    new LinearLayout.LayoutParams(dp(48), dp(42)));
            right.addView(mapHeader);
            addGap(right, 6);
            right.addView(mapContainer(), new LinearLayout.LayoutParams(-1, 0, 1));
            ScrollView leftScroll = new ScrollView(this);
            leftScroll.setFillViewport(true);
            leftScroll.setClipToPadding(false);
            leftScroll.addView(left, new ScrollView.LayoutParams(-1, -2));
            LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0, -1, 0.88f);
            leftLp.setMargins(0, 0, dp(9), 0);
            body.addView(leftScroll, leftLp);
            body.addView(right, new LinearLayout.LayoutParams(0, -1, 1.12f));
            root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        }

        LinearLayout dock = new LinearLayout(this);
        dock.setGravity(Gravity.CENTER);
        dock.setPadding(dp(5), dp(4), dp(5), dp(2));
        dock.setBackgroundColor(Color.rgb(12, 18, 26));
        dock.addView(iconButton("⌂", "App launcher", v -> setScreenMode(2)),
                new LinearLayout.LayoutParams(0, dp(44), 1));
        dock.addView(iconButton("▣", "Split dashboard", v -> setScreenMode(0)),
                new LinearLayout.LayoutParams(0, dp(44), 1));
        dock.addView(iconButton("➤", "Full navigation", v -> setScreenMode(1)),
                new LinearLayout.LayoutParams(0, dp(44), 1));
        dock.addView(iconButton("◎", "Recenter map", v -> recenterMap()),
                new LinearLayout.LayoutParams(0, dp(44), 1));
        root.addView(dock, new LinearLayout.LayoutParams(-1, dp(48)));
        return root;
    }

    private void launchPackage(String packageName, String label) {
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage(packageName);
            if (launch != null) startActivity(launch);
            else if ("Phone".equals(label)) openPhone();
            else if ("Settings".equals(label)) startActivity(new Intent(Settings.ACTION_SETTINGS));
            else Toast.makeText(this, label + " is not installed", Toast.LENGTH_SHORT).show();
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, label + " is unavailable", Toast.LENGTH_SHORT).show();
        }
    }

    private void openMapSearch() {
        EditText destinationInput = new EditText(this);
        destinationInput.setSingleLine(true);
        destinationInput.setHint("Place, address or landmark");
        String previousDestination = getSharedPreferences("bikeroute", MODE_PRIVATE)
                .getString("last_destination", "");
        if (previousDestination != null && !previousDestination.isEmpty()) {
            destinationInput.setText(previousDestination);
            destinationInput.setSelection(destinationInput.getText().length());
        }
        destinationInput.setTextColor(Color.WHITE);
        destinationInput.setHintTextColor(muted);
        destinationInput.setPadding(dp(12), dp(8), dp(12), dp(8));
        new AlertDialog.Builder(this)
                .setTitle("Where to?")
                .setView(destinationInput)
                .setNegativeButton("CANCEL", null)
                .setPositiveButton("ROUTE", (dialog, which) -> requestMotorcycleRoute(destinationInput.getText().toString().trim()))
                .show();
    }

    private void requestMotorcycleRoute(String destination) {
        if (destination.isEmpty()) {
            Toast.makeText(this, "Enter a destination", Toast.LENGTH_SHORT).show();
            return;
        }
        if (lastLocation == null) {
            Toast.makeText(this, "Waiting for GPS location. Try again outdoors.", Toast.LENGTH_LONG).show();
            return;
        }
        if (routeRequestPending) return;
        routeRequestPending = true;
        lastRerouteAttemptMillis = System.currentTimeMillis();
        if (navigationStatusView != null) navigationStatusView.setText("Finding destination and calculating motorcycle route…");
        NavigationService.calculate(destination, lastLocation.getLatitude(), lastLocation.getLongitude(),
                new NavigationService.Callback() {
                    @Override public void onSuccess(NavigationService.Route route) {
                        routeRequestPending = false;
                        activeDestinationQuery = destination;
                        getSharedPreferences("bikeroute", MODE_PRIVATE).edit()
                                .putString("last_destination", destination).apply();
                        activeRoute = route;
                        activeManeuverIndex = 0;
                        if (map != null) {
                            Style style = map.getStyle();
                            if (style != null) drawRoute(style, route);
                        }
                        String summary = String.format(Locale.getDefault(), "%s  •  %.1f km  •  %.0f min",
                                route.destination, route.distanceKm, route.durationMinutes);
                        if (navigationStatusView != null) navigationStatusView.setText(summary);
                        if (map != null && !route.points.isEmpty()) {
                            map.animateCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLngZoom(
                                    route.points.get(0), 12.5));
                        }
                        Toast.makeText(MainActivity.this, route.firstInstruction, Toast.LENGTH_LONG).show();
                    }
                    @Override public void onError(String message) {
                        routeRequestPending = false;
                        if (navigationStatusView != null) navigationStatusView.setText("Route unavailable — " + message);
                        Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                    }
                });
    }


    private void updateNavigationInstruction(Location location) {
        if (activeRoute == null || location == null || activeRoute.maneuvers == null
                || activeRoute.maneuvers.isEmpty()) return;
        float[] distance = new float[1];
        while (activeManeuverIndex < activeRoute.maneuvers.size() - 1) {
            NavigationService.Maneuver current = activeRoute.maneuvers.get(activeManeuverIndex);
            NavigationService.Maneuver following = activeRoute.maneuvers.get(activeManeuverIndex + 1);
            float[] currentDistance = new float[1];
            float[] followingDistance = new float[1];
            Location.distanceBetween(location.getLatitude(), location.getLongitude(),
                    current.location.getLatitude(), current.location.getLongitude(), currentDistance);
            Location.distanceBetween(location.getLatitude(), location.getLongitude(),
                    following.location.getLatitude(), following.location.getLongitude(), followingDistance);
            // Advance if the rider reaches this turn or has clearly passed it.
            if (currentDistance[0] <= 35f || followingDistance[0] + 12f < currentDistance[0]) {
                activeManeuverIndex++;
            } else {
                break;
            }
        }
        NavigationService.Maneuver next = activeRoute.maneuvers.get(activeManeuverIndex);
        if (navigationStatusView != null) {
            navigationStatusView.setText("NEXT  •  " + next.instruction);
        }
    }

    private void maybeReroute(Location location) {
        if (activeRoute == null || activeDestinationQuery == null || routeRequestPending
                || location == null || !location.hasAccuracy() || location.getAccuracy() > 30f
                || activeRoute.points.isEmpty()) return;
        long now = System.currentTimeMillis();
        if (now - lastRerouteAttemptMillis < 30000L) return;
        float[] distance = new float[1];
        float nearestMeters = Float.MAX_VALUE;
        for (LatLng point : activeRoute.points) {
            Location.distanceBetween(location.getLatitude(), location.getLongitude(),
                    point.getLatitude(), point.getLongitude(), distance);
            if (distance[0] < nearestMeters) nearestMeters = distance[0];
            if (nearestMeters < 80f) return;
        }
        if (nearestMeters > 120f) {
            lastRerouteAttemptMillis = now;
            if (navigationStatusView != null) navigationStatusView.setText("Off route — recalculating motorcycle route…");
            requestMotorcycleRoute(activeDestinationQuery);
        }
    }

    private void drawRoute(Style style, NavigationService.Route route) {
        try {
            if (style.getSource("bikeroute-route-source") != null) {
                style.removeLayer("bikeroute-route-line");
                style.removeSource("bikeroute-route-source");
            }
            List<Point> coordinates = new java.util.ArrayList<>();
            for (LatLng point : route.points) {
                coordinates.add(Point.fromLngLat(point.getLongitude(), point.getLatitude()));
            }
            GeoJsonSource source = new GeoJsonSource("bikeroute-route-source",
                    Feature.fromGeometry(LineString.fromLngLats(coordinates)));
            style.addSource(source);
            LineLayer line = new LineLayer("bikeroute-route-line", "bikeroute-route-source");
            line.withProperties(
                    PropertyFactory.lineColor("#00AEFF"),
                    PropertyFactory.lineWidth(5f),
                    PropertyFactory.lineCap("round"),
                    PropertyFactory.lineJoin("round"));
            style.addLayer(line);
        } catch (Exception error) {
            Toast.makeText(this, "Unable to display route on map", Toast.LENGTH_SHORT).show();
        }
    }

    private final Runnable musicRefresher = new Runnable() {
        @Override public void run() {
            refreshMusic();
            refreshNotifications();
            refreshPhoneLink();
            if (!isFinishing()) handler.postDelayed(this, MUSIC_REFRESH_MS);
        }
    };

    private View musicPanel() {
        LinearLayout music = new LinearLayout(this);
        music.setOrientation(LinearLayout.VERTICAL);
        music.setPadding(dp(10), dp(9), dp(10), dp(9));
        music.setBackground(cardBackground(Color.rgb(12, 39, 57), 18));
        music.setElevation(dp(3));
        music.addView(text("NOW PLAYING", 10, blue, true));
        LinearLayout trackRow = new LinearLayout(this);
        trackRow.setGravity(Gravity.CENTER_VERTICAL);
        trackArtworkView = new ImageView(this);
        trackArtworkView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        trackArtworkView.setBackgroundColor(Color.rgb(29, 48, 65));
        trackArtworkView.setImageResource(android.R.drawable.ic_media_play);
        LinearLayout.LayoutParams artLp = new LinearLayout.LayoutParams(dp(62), dp(62));
        artLp.setMargins(0, dp(5), dp(9), dp(5));
        trackRow.addView(trackArtworkView, artLp);
        LinearLayout trackText = new LinearLayout(this);
        trackText.setOrientation(LinearLayout.VERTICAL);
        trackText.setGravity(Gravity.CENTER_VERTICAL);
        trackTitleView = text("No active music", 15, Color.WHITE, true);
        trackArtistView = text("Connect a music session", 10, muted, false);
        trackTitleView.setMaxLines(2);
        trackArtistView.setMaxLines(1);
        trackText.addView(trackTitleView);
        trackText.addView(trackArtistView);
        trackRow.addView(trackText, new LinearLayout.LayoutParams(0, -1, 1));
        music.addView(trackRow, new LinearLayout.LayoutParams(-1, dp(72)));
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

    private void refreshPhoneLink() {
        if (phoneLinkStatusView == null) return;
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) {
            phoneLinkStatusView.setText("Bluetooth unavailable on this dashboard");
            return;
        }
        if (!adapter.isEnabled()) {
            phoneLinkStatusView.setText("Bluetooth is off  •  Tap PAIR iQOO");
            return;
        }
        try {
            java.util.Set<BluetoothDevice> paired = adapter.getBondedDevices();
            String iqooName = null;
            if (paired != null) {
                for (BluetoothDevice device : paired) {
                    String name = device.getName();
                    if (name != null && name.toLowerCase(Locale.ROOT).contains("iqoo")) {
                        iqooName = name;
                        break;
                    }
                }
            }
            phoneLinkStatusView.setText(iqooName == null
                    ? "iQOO not paired yet  •  Tap PAIR iQOO"
                    : iqooName + " paired  •  Android Auto receiver pending");
        } catch (SecurityException denied) {
            phoneLinkStatusView.setText("Allow Bluetooth access in Android settings");
        }
    }

    private void openAndroidAutoReceiver() {
        try {
            Intent receiver = new Intent();
            receiver.setClassName(this, "com.andrerinas.openheadunit.main.MainActivity");
            startActivity(receiver);
        } catch (ActivityNotFoundException | SecurityException error) {
            Toast.makeText(this, "Android Auto receiver is unavailable. Reopen BikeRoute after its receiver build is installed.", Toast.LENGTH_LONG).show();
        }
    }

    private void openBluetoothSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
        } catch (ActivityNotFoundException error) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (ActivityNotFoundException ignored) {
                Toast.makeText(this, "Open Bluetooth settings on the dashboard", Toast.LENGTH_SHORT).show();
            }
        }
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
                if (trackArtworkView != null) trackArtworkView.setImageResource(android.R.drawable.ic_media_play);
                return;
            }
            MediaMetadata metadata = activeMediaController.getMetadata();
            if (metadata != null) {
                String title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE);
                String artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST);
                trackTitleView.setText(title == null || title.isEmpty() ? "Unknown track" : title);
                trackArtistView.setText(artist == null || artist.isEmpty() ? "Music playing" : artist);
                if (trackArtworkView != null) {
                    Bitmap artwork = metadata.getBitmap(MediaMetadata.METADATA_KEY_ART);
                    if (artwork == null) artwork = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                    if (artwork != null) trackArtworkView.setImageBitmap(artwork);
                    else trackArtworkView.setImageResource(android.R.drawable.ic_media_play);
                }
            } else {
                trackTitleView.setText("Music session connected");
                trackArtistView.setText("Track details unavailable");
            }
        } catch (SecurityException denied) {
            if (trackTitleView != null) {
                trackTitleView.setText("Notification access needed");
                trackArtistView.setText("Tap CONNECT MUSIC below");
                if (trackArtworkView != null) trackArtworkView.setImageResource(android.R.drawable.ic_media_play);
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


    private void loadRideStats() {
        SharedPreferences p = getSharedPreferences("bikeroute_trip", MODE_PRIVATE);
        tripDistanceMeters = p.getFloat("distance_m", 0f);
        tripMaxSpeedKmh = p.getFloat("max_speed", 0f);
        tripDurationMillis = p.getLong("duration_ms", 0L);
    }

    private void updateRideStats(Location location) {
        // Loose fixes create artificial distance while parked; only use reasonably accurate GPS.
        if (location == null || !location.hasAccuracy() || location.getAccuracy() > 30f) return;
        float speedKmh = location.hasSpeed() ? location.getSpeed() * 3.6f : 0f;
        boolean validSpeed = location.hasSpeed() && !Float.isNaN(speedKmh)
                && !Float.isInfinite(speedKmh) && speedKmh >= 3f && speedKmh <= 220f;
        if (android.os.Build.VERSION.SDK_INT >= 26 && location.hasSpeedAccuracy()
                && location.getSpeedAccuracyMetersPerSecond() > 5f) {
            validSpeed = false;
        }
        if (validSpeed && speedKmh > tripMaxSpeedKmh) {
            tripMaxSpeedKmh = speedKmh;
        }
        if (previousTripLocation != null) {
            float segmentMeters = previousTripLocation.distanceTo(location);
            long deltaMillis = location.getTime() - previousTripLocationTime;
            if (segmentMeters >= 2.5f && segmentMeters < 1000f
                    && deltaMillis > 0L && deltaMillis <= 15000L) {
                float segmentSpeedKmh = (segmentMeters / (deltaMillis / 1000f)) * 3.6f;
                if (segmentSpeedKmh >= 2f && segmentSpeedKmh <= 220f) {
                    tripDistanceMeters += segmentMeters;
                    // Count only time actually spent moving, not time parked with the dashboard open.
                    if (validSpeed || segmentSpeedKmh >= 3f) {
                        tripDurationMillis += deltaMillis;
                    }
                }
            }
        }
        previousTripLocation = new Location(location);
        previousTripLocationTime = location.getTime();
        getSharedPreferences("bikeroute_trip", MODE_PRIVATE).edit()
                .putFloat("distance_m", (float) tripDistanceMeters)
                .putFloat("max_speed", tripMaxSpeedKmh)
                .putLong("duration_ms", tripDurationMillis)
                .apply();
        refreshRideStats();
    }

    private View rideStatsPanel() {
        LinearLayout p = new LinearLayout(this); p.setOrientation(LinearLayout.VERTICAL); p.setPadding(dp(9), dp(7), dp(9), dp(6)); p.setBackground(cardBackground(Color.rgb(17,29,41), 16));
        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(text("RIDE INFORMATION",10,blue,true), new LinearLayout.LayoutParams(0,-2,1));
        TextView reset = text("RESET",9,muted,true);
        reset.setPadding(dp(8),dp(2),dp(2),dp(2));
        reset.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Reset ride statistics?")
                .setMessage("This clears the saved distance, moving time and speed records.")
                .setNegativeButton("CANCEL", null)
                .setPositiveButton("RESET", (dialog, which) -> resetRideStats())
                .show());
        heading.addView(reset);
        p.addView(heading);
        LinearLayout a = new LinearLayout(this); a.setGravity(Gravity.CENTER_VERTICAL);
        tripDistanceView = text("0.0 km",14,Color.WHITE,true); tripTimeView = text("00:00",14,Color.WHITE,true);
        a.addView(tripDistanceView,new LinearLayout.LayoutParams(0,-2,1)); a.addView(tripTimeView,new LinearLayout.LayoutParams(0,-2,1)); p.addView(a);
        LinearLayout b = new LinearLayout(this); b.setGravity(Gravity.CENTER_VERTICAL);
        tripAverageView = text("AVG --",11,muted,true); tripMaxView = text("MAX --",11,muted,true);
        b.addView(tripAverageView,new LinearLayout.LayoutParams(0,-2,1)); b.addView(tripMaxView,new LinearLayout.LayoutParams(0,-2,1)); p.addView(b); refreshRideStats(); return p;
    }
    private void refreshRideStats() {
        if (tripDistanceView == null) return;
        long elapsed = Math.max(0L, tripDurationMillis / 1000L);
        long h = elapsed / 3600L, m = (elapsed % 3600L) / 60L, sec = elapsed % 60L;
        String duration = h > 0
                ? String.format(Locale.getDefault(), "%d:%02d:%02d", h, m, sec)
                : String.format(Locale.getDefault(), "%02d:%02d", m, sec);
        double km = tripDistanceMeters / 1000.0;
        double average = elapsed > 0 ? km / (elapsed / 3600.0) : 0.0;
        tripDistanceView.setText(String.format(Locale.getDefault(), "%.1f km", km));
        tripTimeView.setText(duration);
        tripAverageView.setText(String.format(Locale.getDefault(), "AVG %.1f km/h", average));
        tripMaxView.setText(String.format(Locale.getDefault(), "MAX %.0f km/h", tripMaxSpeedKmh));
    }


    private void resetRideStats() {
        tripDistanceMeters = 0;
        tripMaxSpeedKmh = 0;
        tripDurationMillis = 0;
        previousTripLocation = lastLocation == null ? null : new Location(lastLocation);
        previousTripLocationTime = lastLocation == null ? 0L : lastLocation.getTime();
        getSharedPreferences("bikeroute_trip", MODE_PRIVATE).edit().clear().apply();
        refreshRideStats();
        Toast.makeText(this, "Ride statistics reset", Toast.LENGTH_SHORT).show();
    }

    private View speedometerView() {
        LinearLayout speedPanel = new LinearLayout(this);
        speedPanel.setOrientation(LinearLayout.VERTICAL);
        speedPanel.setGravity(Gravity.CENTER);
        speedPanel.setBackground(cardBackground(Color.rgb(12, 39, 57), 18));
        speedPanel.setElevation(dp(3));
        speedPanel.addView(text("GPS SPEED  •  KM/H", 10, blue, true));
        speedView = text("--", 48, Color.WHITE, true);
        speedPanel.addView(speedView);
        return speedPanel;
    }

    private LinearLayout panelColumn() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        box.setBackground(cardBackground(panel, 20));
        box.setElevation(dp(4));
        return box;
    }

    private android.graphics.drawable.GradientDrawable cardBackground(int color, int radiusDp) {
        android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radiusDp));
        shape.setStroke(dp(1), Color.argb(35, 150, 190, 220));
        return shape;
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