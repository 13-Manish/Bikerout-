package com.emperorunknown.bikeroute;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private final int background = Color.rgb(13, 17, 23);
    private final int panel = Color.rgb(25, 32, 42);
    private final int blue = Color.rgb(0, 174, 255);
    private final int muted = Color.rgb(155, 170, 188);
    private boolean navigationOnly = false;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        showDashboard();
    }

    private void showDashboard() {
        setContentView(buildDashboard());
    }

    private View buildDashboard() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setPadding(dp(18), dp(14), dp(18), dp(14));
        root.setBackgroundColor(background);

        if (navigationOnly) {
            LinearLayout navPanel = panelColumn();
            LinearLayout toolbar = new LinearLayout(this);
            toolbar.setOrientation(LinearLayout.HORIZONTAL);
            toolbar.setGravity(Gravity.CENTER_VERTICAL);

            TextView title = text("BIKEROUTE  /  NAVIGATION", 18, Color.WHITE, true);
            toolbar.addView(title, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            toolbar.addView(actionButton("SPLIT SCREEN", new View.OnClickListener() {
                @Override public void onClick(View v) {
                    navigationOnly = false;
                    showDashboard();
                }
            }), new LinearLayout.LayoutParams(dp(170), dp(48)));
            navPanel.addView(toolbar);
            addGap(navPanel, 12);

            TextView map = mapPlaceholder();
            navPanel.addView(map, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
            root.addView(navPanel, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));
            return root;
        }

        LinearLayout left = panelColumn();
        LinearLayout right = panelColumn();

        left.addView(text("BIKEROUTE", 20, Color.WHITE, true));
        left.addView(text("RIDE • CONNECT • EXPLORE", 10, blue, true));
        addGap(left, 26);
        left.addView(text("NOW PLAYING", 11, muted, true));
        addGap(left, 8);
        left.addView(text("♪", 48, blue, true));
        left.addView(text("Your music will appear here", 15, Color.WHITE, true));
        left.addView(text("Connect your phone to control playback", 11, muted, false));
        addGap(left, 22);
        left.addView(text("PHONE & NOTIFICATIONS", 11, muted, true));
        left.addView(text("Waiting for phone connection", 13, Color.WHITE, false));

        LinearLayout navToolbar = new LinearLayout(this);
        navToolbar.setOrientation(LinearLayout.HORIZONTAL);
        navToolbar.setGravity(Gravity.CENTER_VERTICAL);
        navToolbar.addView(text("NAVIGATION", 18, Color.WHITE, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        navToolbar.addView(actionButton("NAV ONLY", new View.OnClickListener() {
            @Override public void onClick(View v) {
                navigationOnly = true;
                showDashboard();
            }
        }), new LinearLayout.LayoutParams(dp(125), dp(44)));
        right.addView(navToolbar);
        addGap(right, 8);

        right.addView(mapPlaceholder(), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        addGap(right, 12);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        actions.addView(actionButton("MAPS", new View.OnClickListener() {
            @Override public void onClick(View v) { openMaps(); }
        }), weightedButton());
        actions.addView(actionButton("PHONE", new View.OnClickListener() {
            @Override public void onClick(View v) { openPhone(); }
        }), weightedButton());
        actions.addView(actionButton("APPS", new View.OnClickListener() {
            @Override public void onClick(View v) { openApps(); }
        }), weightedButton());
        right.addView(actions);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.MATCH_PARENT, 0.9f);
        lp.setMargins(0, 0, dp(12), 0);
        root.addView(left, lp);
        root.addView(right, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.MATCH_PARENT, 1.1f));
        return root;
    }

    private TextView mapPlaceholder() {
        TextView map = text("Your route will appear here", 16, muted, true);
        map.setGravity(Gravity.CENTER);
        map.setBackgroundColor(Color.rgb(18, 26, 36));
        return map;
    }

    private LinearLayout panelColumn() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(16), dp(18), dp(16));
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

    private Button actionButton(String label, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextColor(Color.WHITE);
        button.setTextSize(12);
        button.setAllCaps(true);
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(blue));
        button.setOnClickListener(listener);
        return button;
    }

    private LinearLayout.LayoutParams weightedButton() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(48), 1);
        p.setMargins(dp(4), 0, dp(4), 0);
        return p;
    }

    private void addGap(LinearLayout box, int height) {
        View gap = new View(this);
        box.addView(gap, new LinearLayout.LayoutParams(1, dp(height)));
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
