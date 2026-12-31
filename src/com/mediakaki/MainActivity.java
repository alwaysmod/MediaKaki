package com.mediakaki;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.service.media.MediaBrowserService;
import android.service.notification.NotificationListenerService;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.text.Collator;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Turns the widget on and off, asks for its permissions and picks the apps it shows. */
public class MainActivity extends Activity {
    private static final class App {
        String id, name, kind;
        Drawable icon;
    }

    /** Opens the app and starts the update. */
    static final String UPDATE = "com.mediakaki.UPDATE";
    private static final String LISTENING = "listening", DRAWING = "drawing";
    private static final String POSTING = "android.permission.POST_NOTIFICATIONS";

    private static final int STOP_INK = 0xFFFDA4AF;

    private Ui ui;
    private SharedPreferences prefs;
    private Toggle show;
    private GridLayout grid;
    private int listing;  // Which reading of the app list is the latest.
    private TextView count;
    private AlertDialog prompt;
    private Updater updater;
    private UpdateBanner banner;
    private TextView check, credit;
    private final Set<String> skipped = new HashSet<>();  // Put off until the next start.
    private boolean away;  // In a settings screen that a prompt opened.

    private final SharedPreferences.OnSharedPreferenceChangeListener changes = (p, key) -> {
        if (Settings.SHOW.equals(key)) show.set(p.getBoolean(Settings.SHOW, true));
        if (Settings.LYRICS_CREDIT.equals(key)) showCredit();
        // Close in the notification, with this screen open.
        if (Settings.STOPPED.equals(key) && p.getBoolean(key, false)) finishAndRemoveTask();
    };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ui = new Ui(this);
        prefs = Settings.of(this);

        LinearLayout page = ui.column();
        page.setPadding(ui.dp(26), ui.dp(20), ui.dp(26), ui.dp(24));

        boolean wide = getResources().getConfiguration().screenWidthDp >= 700;
        // On a narrow screen the controls go below the name instead of beside it.
        boolean across = getResources().getConfiguration().screenWidthDp >= 1080;
        LinearLayout header = across ? ui.row() : ui.column();
        header.addView(brand(), across ? new LinearLayout.LayoutParams(0, Ui.WRAP, 1)
                : Ui.size(Ui.MATCH, Ui.WRAP));
        LinearLayout main = ui.row();
        main.setBackground(ui.box(0x0DFFFFFF, 0x17FFFFFF, 18));
        main.setPadding(ui.dp(20), ui.dp(12), ui.dp(16), ui.dp(12));
        TextView label = ui.text(ui.semibold, 17, Ui.INK);
        label.setText("Show widget");
        main.addView(label);
        show = new Toggle(this);
        main.addView(show, ui.margins(Ui.size(ui.dp(58), ui.dp(32)), 14, 0, 0, 0));
        main.setOnClickListener(v -> setShown(!prefs.getBoolean(Settings.SHOW, true)));
        header.addView(position(), ui.margins(Ui.size(across ? Ui.WRAP : Ui.MATCH, Ui.WRAP),
                0, across ? 0 : 16, across ? 12 : 0, 0));
        header.addView(moving(), ui.margins(Ui.size(across ? Ui.WRAP : Ui.MATCH, Ui.WRAP),
                0, across ? 0 : 12, across ? 12 : 0, 0));
        header.addView(main, ui.margins(Ui.size(across ? Ui.WRAP : Ui.MATCH, Ui.WRAP),
                0, across ? 0 : 12, 0, 0));
        page.addView(header);

        updater = Updater.of(this);
        banner = new UpdateBanner(this, ui, updater, wide, () -> open(new Intent(
                android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + getPackageName()))));
        page.addView(banner, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 20, 0, 0));

        TextView heading = ui.text(ui.display, 19, Ui.INK);
        heading.setText("Show the widget for");
        page.addView(heading, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 24, 0, 0));
        count = ui.text(ui.regular, 14, Ui.ink(.62f));
        count.setSingleLine(false);
        page.addView(count, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 6, 0, 0));

        grid = new GridLayout(this);
        grid.setColumnCount(wide ? 2 : 1);
        page.addView(grid, ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), -6, 10, -6, 0));

        page.addView(stop(), stopParams());

        page.addView(footer(), ui.margins(Ui.size(Ui.MATCH, Ui.WRAP), 0, 18, 0, 0));

        ScrollView scroll = new ScrollView(this);
        scroll.setBackground(ui.backdrop(620));
        scroll.setFillViewport(true);
        scroll.addView(page);
        setContentView(scroll);
        if (saved == null) handle(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handle(intent);
    }

    private void handle(Intent intent) {
        // Not when reopened from the recent apps, which repeats the old intent.
        if (UPDATE.equals(intent.getAction())
                && (intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0) {
            updater.update();
        }
    }

    /** Which side of the screen the widget sits on. */
    private View position() {
        LinearLayout box = ui.row();
        box.setBackground(ui.box(0x0DFFFFFF, 0x17FFFFFF, 18));
        box.setPadding(ui.dp(20), ui.dp(12), ui.dp(16), ui.dp(12));
        TextView label = ui.text(ui.semibold, 17, Ui.INK);
        label.setText("Position");
        box.addView(label);
        LinearLayout choice = ui.row();
        choice.setBackground(ui.fill(0x1FFFFFFF, 16));
        choice.setPadding(ui.dp(3), ui.dp(3), ui.dp(3), ui.dp(3));
        TextView[] sides = new TextView[2];  // Left, then right.
        for (int i = 0; i < sides.length; i++) {
            boolean left = i == 0;
            sides[i] = ui.text(ui.semibold, 15, Ui.INK);
            sides[i].setText(left ? "Left" : "Right");
            sides[i].setGravity(Gravity.CENTER);
            // Tapping the side already chosen also brings a dragged widget back to it.
            sides[i].setOnClickListener(v -> {
                Settings.setLeft(prefs, left);
                mark(sides);
            });
            choice.addView(sides[i], Ui.size(ui.dp(72), ui.dp(32)));
        }
        mark(sides);
        box.addView(choice, ui.margins(Ui.size(Ui.WRAP, Ui.WRAP), 14, 0, 0, 0));
        return box;
    }

    private void mark(TextView[] sides) {
        int chosen = prefs.getBoolean(Settings.LEFT, false) ? 0 : 1;
        for (int i = 0; i < sides.length; i++) {
            sides[i].setSelected(i == chosen);
            sides[i].setTextColor(i == chosen ? 0xFFFFFFFF : 0xFFB9C2DA);
            sides[i].setBackground(i == chosen ? ui.gradient(13) : null);
        }
    }

    /** Whether the widget moves; long titles scroll either way. */
    private View moving() {
        LinearLayout box = ui.row();
        box.setBackground(ui.box(0x0DFFFFFF, 0x17FFFFFF, 18));
        box.setPadding(ui.dp(20), ui.dp(12), ui.dp(16), ui.dp(12));
        TextView label = ui.text(ui.semibold, 17, Ui.INK);
        label.setText("Animations");
        box.addView(label);
        Toggle toggle = new Toggle(this);
        toggle.set(prefs.getBoolean(Settings.ANIMATE, true));
        box.addView(toggle, ui.margins(Ui.size(ui.dp(58), ui.dp(32)), 14, 0, 0, 0));
        box.setOnClickListener(v -> {
            boolean on = !prefs.getBoolean(Settings.ANIMATE, true);
            prefs.edit().putBoolean(Settings.ANIMATE, on).apply();
            toggle.set(on);
        });
        return box;
    }

    /** The app's icon and name. */
    private View brand() {
        LinearLayout brand = ui.row();
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_header);
        brand.addView(icon, Ui.size(ui.dp(57), ui.dp(37)));
        TextView name = ui.text(ui.display, 34, Ui.INK);
        name.setText("MediaKaki");
        brand.addView(name, ui.margins(Ui.size(Ui.WRAP, Ui.WRAP), 13, 0, 0, 0));
        return brand;
    }

    /** Turns everything off until the app is opened again. */
    private View stop() {
        TextView stop = ui.text(ui.semibold, 16, STOP_INK);
        stop.setText("Stop MediaKaki");
        stop.setGravity(Gravity.CENTER);
        stop.setBackground(ui.ripple(ui.box(0x14FB7185, 0x77FB7185, 16), 16));
        stop.setOnClickListener(v -> {
            AlertDialog ask = new AlertDialog.Builder(this)
                    .setTitle("Stop MediaKaki?")
                    .setMessage("Removes the widget and its notification, and stops update checks. "
                            + "It stays off until you open MediaKaki again.")
                    .setPositiveButton("Stop", (d, which) -> {
                        prefs.edit().putBoolean(Settings.STOPPED, true).apply();
                        Notice.remove(this);
                        Notice.removeUpdate(this);
                        finishAndRemoveTask();
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
            ask.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(STOP_INK);
        });
        return stop;
    }

    private LinearLayout.LayoutParams stopParams() {
        LinearLayout.LayoutParams p = Ui.size(ui.dp(260), ui.dp(50));
        p.gravity = Gravity.CENTER_HORIZONTAL;
        p.topMargin = ui.dp(28);
        return p;
    }

    /** The version, a way to look for a newer one, and the link to the source. */
    private View footer() {
        LinearLayout footer = ui.column();
        footer.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView version = ui.text(ui.regular, 13, Ui.ink(.5f));
        version.setText("MediaKaki " + Updater.of(this).installed);
        footer.addView(version, Ui.size(Ui.WRAP, Ui.WRAP));
        credit = ui.text(ui.regular, 13, Ui.ink(.5f));
        credit.setPadding(0, ui.dp(8), 0, 0);
        footer.addView(credit, Ui.size(Ui.WRAP, Ui.WRAP));
        check = ui.text(ui.semibold, 14, Ui.CYAN);
        check.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), 0);
        check.setOnClickListener(v -> updater.check(true));
        footer.addView(check, Ui.size(Ui.WRAP, Ui.WRAP));
        String url = getString(R.string.github_url);
        TextView link = ui.text(ui.semibold, 14, Ui.CYAN);
        link.setText(url);
        link.setPaintFlags(link.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
        link.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
        link.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, "No browser to open the link.", Toast.LENGTH_LONG).show();
            }
        });
        footer.addView(link, Ui.size(Ui.WRAP, Ui.WRAP));
        return footer;
    }

    @Override
    protected void onStart() {
        super.onStart();
        prefs.edit().remove(Settings.STOPPED).apply();  // Opening the app starts it again.
        prefs.registerOnSharedPreferenceChangeListener(changes);
        show.set(prefs.getBoolean(Settings.SHOW, true));
        showApps();
        Notice.post(this);
        updater.listen(this::showUpdate);
        updater.check(false);
        showUpdate();
        showCredit();
        if (MediaListener.allowed(this)) {
            // In case the system dropped the service, for instance after an update.
            NotificationListenerService.requestRebind(
                    new android.content.ComponentName(this, MediaListener.class));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        away = false;
        MediaListener.nudge();  // A permission may have been granted.
        askPermission();  // Also on returning from a permission screen.
        updater.resume();
    }

    @Override
    protected void onStop() {
        // Leaving the app, as opposed to going to allow something: ask afresh next time.
        if (!away) {
            skipped.clear();
            if (prompt != null) prompt.dismiss();
        }
        prefs.unregisterOnSharedPreferenceChangeListener(changes);
        updater.listen(null);
        super.onStop();
    }

    private void showCredit() {
        String line = prefs.getString(Settings.LYRICS_CREDIT, null);
        credit.setText(line);
        credit.setVisibility(line == null ? View.GONE : View.VISIBLE);
    }

    private void showUpdate() {
        banner.refresh();
        Updater.Check found = updater.check;
        check.setText(found == Updater.Check.RUNNING ? "Checking\u2026"
                : found == Updater.Check.LATEST ? "You have the latest version."
                : found == Updater.Check.FAILED ? "Couldn\u2019t check for updates."
                : "Check for updates");
    }

    private void setShown(boolean on) {
        prefs.edit().putBoolean(Settings.SHOW, on).apply();
    }

    /** Asks for the first permission that is missing and has not been put off. */
    private void askPermission() {
        if (prompt != null && prompt.isShowing()) return;
        if (!skipped.contains(LISTENING) && !MediaListener.allowed(this)) {
            ask(LISTENING, "Notification access",
                    "Lets MediaKaki see what other apps are playing.",
                    () -> open(new Intent(
                            android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        } else if (!skipped.contains(DRAWING) && !android.provider.Settings.canDrawOverlays(this)) {
            ask(DRAWING, "Display over other apps", "Lets the widget float above other apps.",
                    () -> open(new Intent(
                            android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + getPackageName()))));
        } else if (!skipped.contains(POSTING)
                && !getSystemService(NotificationManager.class).areNotificationsEnabled()) {
            ask(POSTING, "Show notifications",
                    "For the notification that hides and shows the widget.", this::allowPosting);
        }
    }

    private void ask(String permission, String title, String why, BooleanSupplier allow) {
        // Android 13 and newer may grey out the switch for an app installed from a file.
        if (Build.VERSION.SDK_INT >= 33 && !permission.equals(POSTING)) {
            why += "\n\nIf the switch is greyed out, open this app's info page, then "
                    + "\u22ee \u203a Allow restricted settings.";
        }
        prompt = new AlertDialog.Builder(this)
                .setTitle("Allow: " + title)
                .setMessage(why)
                .setPositiveButton("Allow", (d, which) -> {
                    if (allow.getAsBoolean()) return;
                    skipped.add(permission);  // There is no way to grant it from here.
                    getWindow().getDecorView().post(this::askPermission);
                })
                .setNegativeButton("Not now", (d, which) -> d.cancel())
                .setOnCancelListener(d -> {
                    skipped.add(permission);
                    // After this dialog has gone, so that the next one can show.
                    getWindow().getDecorView().post(this::askPermission);
                })
                .show();
    }

    /** Android 13 and newer can ask in place, until the user has said no. */
    private boolean allowPosting() {
        if (Build.VERSION.SDK_INT >= 33 && (!prefs.getBoolean("asked", false)
                || shouldShowRequestPermissionRationale(POSTING))) {
            prefs.edit().putBoolean("asked", true).apply();
            requestPermissions(new String[] {POSTING}, 0);
            return true;
        } else {
            return open(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName()));
        }
    }

    /** Whether the device has that settings screen; some car units leave them out. */
    private boolean open(Intent settings) {
        try {
            startActivity(settings);
            away = true;
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, "This device has no settings screen for that.",
                    Toast.LENGTH_LONG).show();
        }
        return away;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        skipped.add(POSTING);  // Answered: do not ask again straight away.
        Notice.post(this);
    }

    /** Media apps, apps that have played something, and the ones that are on by default. */
    private List<App> apps() {
        PackageManager packages = getPackageManager();
        Set<String> ids = new HashSet<>(Settings.seen(prefs));
        ids.addAll(Settings.DEFAULT_APPS);
        for (ResolveInfo r : packages.queryIntentServices(
                new Intent(MediaBrowserService.SERVICE_INTERFACE), 0)) {
            ids.add(r.serviceInfo.packageName);
        }
        for (ResolveInfo r : packages.queryIntentActivities(new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_APP_MUSIC), 0)) {
            ids.add(r.activityInfo.packageName);
        }
        ids.remove(getPackageName());

        List<App> apps = new ArrayList<>();
        for (String id : ids) {
            try {
                ApplicationInfo info = packages.getApplicationInfo(id, 0);
                App app = new App();
                app.id = id;
                app.name = packages.getApplicationLabel(info).toString();
                app.icon = packages.getApplicationIcon(info);
                app.kind = info.category == ApplicationInfo.CATEGORY_AUDIO ? "Audio"
                        : info.category == ApplicationInfo.CATEGORY_VIDEO ? "Video" : "Media";
                apps.add(app);
            } catch (PackageManager.NameNotFoundException e) {
                // Not installed.
            }
        }
        Collator order = Collator.getInstance();
        apps.sort((a, b) -> {
            boolean first = Settings.shows(prefs, a.id), second = Settings.shows(prefs, b.id);
            return first != second ? (first ? -1 : 1) : order.compare(a.name, b.name);
        });
        return apps;
    }

    /** Reading every app's name and icon takes a while, so not on the screen's own thread. */
    private void showApps() {
        int asked = ++listing;
        new Thread(() -> {
            List<App> apps = apps();
            runOnUiThread(() -> {
                if (asked != listing || isDestroyed()) return;
                grid.removeAllViews();
                for (App app : apps) grid.addView(tile(app, apps), tileParams());
                showCount(apps);
            });
        }).start();
    }

    private GridLayout.LayoutParams tileParams() {
        GridLayout.LayoutParams p = new GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED),
                GridLayout.spec(GridLayout.UNDEFINED, 1f));
        p.width = 0;
        p.height = ui.dp(80);
        p.setMargins(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6));
        return p;
    }

    private View tile(App app, List<App> all) {
        LinearLayout tile = ui.row();
        tile.setPadding(ui.dp(20), 0, ui.dp(20), 0);
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(app.icon);
        tile.addView(icon, Ui.size(ui.dp(44), ui.dp(44)));
        LinearLayout names = ui.column();
        TextView name = ui.text(ui.semibold, 18, Ui.INK);
        name.setText(app.name);
        names.addView(name);
        TextView kind = ui.text(ui.regular, 13, Ui.ink(.5f));
        kind.setText(app.kind);
        names.addView(kind, ui.margins(Ui.size(Ui.WRAP, Ui.WRAP), 0, 5, 0, 0));
        tile.addView(names, ui.margins(new LinearLayout.LayoutParams(0, Ui.WRAP, 1), 16, 0, 16, 0));
        Toggle toggle = new Toggle(this);
        tile.addView(toggle, Ui.size(ui.dp(58), ui.dp(32)));
        style(tile, toggle, Settings.shows(prefs, app.id));
        tile.setContentDescription(app.name);
        tile.setOnClickListener(v -> {
            boolean on = !Settings.shows(prefs, app.id);
            Settings.setShows(prefs, app.id, on);
            style(tile, toggle, on);
            showCount(all);
        });
        return tile;
    }

    private void style(View tile, Toggle toggle, boolean on) {
        toggle.set(on);
        tile.setBackground(ui.ripple(ui.box(on ? 0x1222D3EE : 0x0AFFFFFF,
                on ? 0x6622D3EE : 0x17FFFFFF, 20), 20));
        tile.setSelected(on);
    }

    private void showCount(List<App> apps) {
        int on = 0;
        for (App app : apps) if (Settings.shows(prefs, app.id)) on++;
        count.setText("The widget appears only for apps you switch on. "
                + on + " of " + apps.size() + " on.");
    }

    /** An on / off switch in the app's colours. The row around it takes the tap. */
    private final class Toggle extends FrameLayout {
        private final View knob;

        Toggle(Context context) {
            super(context);
            knob = new View(context);
            addView(knob, new LayoutParams(ui.dp(24), ui.dp(24), Gravity.CENTER_VERTICAL));
        }

        void set(boolean on) {
            setBackground(on ? ui.gradient(16) : ui.fill(0x1FFFFFFF, 16));
            knob.setBackground(ui.fill(on ? 0xFFFFFFFF : 0xFFB9C2DA, 12));
            ViewGroup.MarginLayoutParams p = (ViewGroup.MarginLayoutParams) knob.getLayoutParams();
            p.leftMargin = ui.dp(on ? 30 : 4);
            knob.setLayoutParams(p);
        }
    }
}
