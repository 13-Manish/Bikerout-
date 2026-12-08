package com.emperorunknown.bikeroute;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;
import org.maplibre.android.geometry.LatLng;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Online destination search and motorcycle route calculation using Photon and Valhalla. */
public final class NavigationService {
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public interface Callback {
        void onSuccess(Route route);
        void onError(String message);
    }

    public static final class Route {
        public final List<LatLng> points;
        public final double distanceKm;
        public final double durationMinutes;
        public final String destination;
        public final String firstInstruction;
        public final List<Maneuver> maneuvers;

        Route(List<LatLng> points, double distanceKm, double durationMinutes,
              String destination, String firstInstruction, List<Maneuver> maneuvers) {
            this.points = points;
            this.distanceKm = distanceKm;
            this.durationMinutes = durationMinutes;
            this.destination = destination;
            this.firstInstruction = firstInstruction;
            this.maneuvers = maneuvers;
        }
    }

    public static final class Maneuver {
        public final LatLng location;
        public final String instruction;

        Maneuver(LatLng location, String instruction) {
            this.location = location;
            this.instruction = instruction;
        }
    }

    private NavigationService() { }

    public static void calculate(String query, double fromLat, double fromLon, Callback callback) {
        EXECUTOR.execute(() -> {
            try {
                String encoded = URLEncoder.encode(query, "UTF-8");
                JSONObject geocode = getJson("https://photon.komoot.io/api/?q=" + encoded + "&limit=1");
                JSONArray features = geocode.optJSONArray("features");
                if (features == null || features.length() == 0) throw new Exception("No matching destination found");
                JSONObject feature = features.getJSONObject(0);
                JSONArray coordinates = feature.getJSONObject("geometry").getJSONArray("coordinates");
                double toLon = coordinates.getDouble(0);
                double toLat = coordinates.getDouble(1);
                JSONObject properties = feature.optJSONObject("properties");
                String destination = properties == null ? query : properties.optString("name", query);
                if (properties != null && properties.has("city")) destination += ", " + properties.optString("city");

                JSONObject request = new JSONObject();
                JSONArray locations = new JSONArray();
                locations.put(new JSONObject().put("lat", fromLat).put("lon", fromLon));
                locations.put(new JSONObject().put("lat", toLat).put("lon", toLon));
                request.put("locations", locations);
                request.put("costing", "motorcycle");
                request.put("costing_options", new JSONObject().put("motorcycle",
                        new JSONObject().put("use_highways", 0.5).put("use_trails", 0.0)));
                request.put("units", "kilometers");
                request.put("shape_format", "polyline6");
                request.put("directions_type", "instructions");
                request.put("language", "en");

                JSONObject response = postJson("https://valhalla1.openstreetmap.de/route", request);
                JSONObject trip = response.optJSONObject("trip");
                if (trip == null) throw new Exception("The routing service returned no route");
                JSONObject summary = trip.optJSONObject("summary");
                if (summary == null) throw new Exception("The route summary is missing");
                JSONArray legs = trip.optJSONArray("legs");
                if (legs == null || legs.length() == 0) throw new Exception("No route geometry was returned");
                List<LatLng> points = new ArrayList<>();
                List<Maneuver> routeManeuvers = new ArrayList<>();
                String firstInstruction = "Follow the highlighted route";
                for (int i = 0; i < legs.length(); i++) {
                    JSONObject leg = legs.getJSONObject(i);
                    String shape = leg.optString("shape", "");
                    List<LatLng> legPoints = decodePolyline6(shape);
                    int shapeOffset = points.size();
                    points.addAll(legPoints);
                    JSONArray maneuvers = leg.optJSONArray("maneuvers");
                    if (maneuvers != null) {
                        for (int m = 0; m < maneuvers.length(); m++) {
                            JSONObject maneuver = maneuvers.getJSONObject(m);
                            String instruction = maneuver.optString("instruction", "");
                            int shapeIndex = maneuver.optInt("begin_shape_index", 0);
                            if (!instruction.isEmpty() && !legPoints.isEmpty()) {
                                int safeIndex = Math.max(0, Math.min(shapeIndex, legPoints.size() - 1));
                                routeManeuvers.add(new Maneuver(legPoints.get(safeIndex), instruction));
                            }
                            if (i == 0 && m == 0 && !instruction.isEmpty()) {
                                firstInstruction = instruction;
                            }
                        }
                    }
                }
                if (points.size() < 2) throw new Exception("The route geometry is incomplete");
                Route route = new Route(points, summary.optDouble("length", 0),
                        summary.optDouble("time", 0) / 60.0, destination, firstInstruction, routeManeuvers);
                MAIN.post(() -> callback.onSuccess(route));
            } catch (Exception error) {
                String message = error.getMessage() == null ? "Unable to calculate route" : error.getMessage();
                MAIN.post(() -> callback.onError(message));
            }
        });
    }

    private static JSONObject getJson(String address) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        try {
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(18000);
            connection.setRequestProperty("User-Agent", "BikeRoute/0.3 (Android navigation)");
            return new JSONObject(readResponse(connection));
        } finally { connection.disconnect(); }
    }

    private static JSONObject postJson(String address, JSONObject body) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        try {
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(25000);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("User-Agent", "BikeRoute/0.3 (Android navigation)");
            byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
            OutputStream output = connection.getOutputStream();
            output.write(bytes);
            output.close();
            return new JSONObject(readResponse(connection));
        } finally { connection.disconnect(); }
    }

    private static String readResponse(HttpURLConnection connection) throws Exception {
        int status = connection.getResponseCode();
        InputStream stream = status >= 200 && status < 300
                ? connection.getInputStream() : connection.getErrorStream();
        if (stream == null) throw new Exception("Navigation server error (" + status + ")");
        BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
        StringBuilder result = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) result.append(line);
        reader.close();
        if (status < 200 || status >= 300) {
            String detail = result.toString();
            throw new Exception(detail.length() > 180 ? "Navigation server error (" + status + ")" : detail);
        }
        return result.toString();
    }

    private static List<LatLng> decodePolyline6(String encoded) {
        List<LatLng> result = new ArrayList<>();
        int index = 0, latitude = 0, longitude = 0;
        while (index < encoded.length()) {
            int[] lat = decodeValue(encoded, index);
            latitude += lat[0]; index = lat[1];
            int[] lon = decodeValue(encoded, index);
            longitude += lon[0]; index = lon[1];
            result.add(new LatLng(latitude / 1000000.0, longitude / 1000000.0));
        }
        return result;
    }

    private static int[] decodeValue(String encoded, int start) {
        int result = 0, shift = 0, index = start, value;
        do {
            value = encoded.charAt(index++) - 63;
            result |= (value & 0x1f) << shift;
            shift += 5;
        } while (value >= 0x20 && index < encoded.length());
        int decoded = (result & 1) != 0 ? ~(result >> 1) : (result >> 1);
        return new int[]{decoded, index};
    }
}
