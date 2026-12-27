package moe.shizuku.apicheck;

import static rikka.shizuku.TsuyuConstants.*;

import android.annotation.SuppressLint;
import android.app.AppOpsManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.provider.Settings;
import android.util.Log;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import moe.shizuku.server.ITsuyuEventListener;
import rikka.shizuku.Shizuku;
import rikka.shizuku.Tsuyu;
import rikka.shizuku.TsuyuConstants;

/**
 * Calls the service the way apps do, against the target app, on a phone in use: it touches no other app, leaves out what says nothing
 * about the phone, and puts everything back at the end.
 */
public class Checks {

    /** What a check is about. In the order of the screen. */
    public enum Group {
        SERVICE, RIGHTS, USER_SERVICE, COMMANDS,
        EXTENSION, INSTALL, STATES, COMPONENTS, HIDE, APP_OPS, PERMISSIONS, DATA, CACHE, SETTINGS, EVENTS;

        /** Those that only Tsuyu offers. */
        static final EnumSet<Group> OF_TSUYU = EnumSet.range(EXTENSION, EVENTS);
    }

    public enum Status { PASSED, FAILED, NOT_OFFERED }

    public interface Output {
        void check(Group group, Status status, String line);

        /** Something that is no check. */
        void note(String line);
    }

    private interface Step {
        void run() throws Exception;
    }

    static final String TARGET = "io.github.hypercrisis.tsuyucheck.target";
    private static final String TARGET_RECEIVER = "moe.shizuku.apicheck.TargetReceiver";
    private static final String MANAGER = "moe.shizuku.privileged.api";
    private static final String ANIMATION = "animator_duration_scale";
    /** What a quick test has not put back yet. */
    private static final String LEFT = "left";

    private final Context context;
    private final Output output;
    private final File apk;
    private final int user = Process.myUid() / 100000;
    private final Shizuku.UserServiceArgs plain;
    private final Shizuku.UserServiceArgs daemon;
    private volatile boolean canceled;
    private Group group = Group.SERVICE;
    private ArrayList<String> ops = new ArrayList<>();
    private final LinkedBlockingQueue<IBinder> bound = new LinkedBlockingQueue<>();
    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            bound.add(service);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
        }
    };

    /** @param apk the APK of the target flavor */
    Checks(Context context, File apk, Output output) {
        this.context = context;
        this.apk = apk;
        this.output = output;
        plain = userService("plain", false);
        daemon = userService("daemon", true);
    }

    /** The quick test. What fails in one group does not keep the others from running. */
    @SuppressLint("ApplySharedPref")
    void runForUser() {
        if (leftBehind(context)) cleanUp();
        left().edit().putBoolean(LEFT, true).commit();
        boolean tsuyu = Tsuyu.isAvailable();
        try {
            step(Group.SERVICE, this::service);
            step(Group.RIGHTS, this::rights);
            step(Group.USER_SERVICE, this::userServices);
            step(Group.COMMANDS, this::commands);
            if (!tsuyu) {
                for (Group group : Group.OF_TSUYU) output.check(group, Status.NOT_OFFERED, "Tsuyu extension -> not part of this service");
                return;
            }
            step(Group.EXTENSION, this::extension);
            step(Group.INSTALL, this::install);
            // The others need it.
            if (installed()) {
                step(Group.COMPONENTS, this::components);
                step(Group.STATES, this::states);
                step(Group.APP_OPS, this::appOps);
                step(Group.SETTINGS, this::animation);
                step(Group.PERMISSIONS, this::permissions);
                step(Group.HIDE, this::hide);
                step(Group.CACHE, this::cache);
                step(Group.DATA, this::data);
                step(Group.INSTALL, this::uninstall);
            }
        } finally {
            if (!Shizuku.pingBinder()) output.check(Group.SERVICE, Status.FAILED, "service at the end -> gone");
            cleanUp();
            if (leftBehind(context)) output.check(Group.INSTALL, Status.FAILED, "everything put back at the end -> not yet");
        }
    }

    /** Ends the quick test early. It still puts everything back. */
    void cancel() {
        canceled = true;
    }

    boolean isCanceled() {
        return canceled;
    }

    private void step(Group group, Step step) {
        // Without the service everything else fails, and that says nothing.
        if (canceled || !Shizuku.pingBinder()) return;
        this.group = group;
        try {
            step.run();
        } catch (Throwable tr) {
            // The first lines say what happened, the others only how this app got there.
            String[] trace = Log.getStackTraceString(tr).split("\n");
            if (!canceled) output.check(this.group, Status.FAILED, "no exception -> " + String.join("\n", Arrays.copyOf(trace, Math.min(trace.length, 6))));
        }
    }

    private SharedPreferences left() {
        return context.getSharedPreferences(LEFT, Context.MODE_PRIVATE);
    }

    /** Whether a quick test was cut off before it could put everything back. */
    static boolean leftBehind(Context context) {
        return context.getSharedPreferences(LEFT, Context.MODE_PRIVATE).contains(LEFT);
    }

    /** Puts back what the quick test changed. As long as that fails, {@link #leftBehind} stays true. */
    @SuppressLint("ApplySharedPref")
    void cleanUp() {
        SharedPreferences left = left();
        String animation = left.getString(ANIMATION, null);
        quietly(() -> Tsuyu.setAppHidden(TARGET, false, user, 0));
        quietly(() -> Tsuyu.uninstallPackage(TARGET, user, 0));
        if (animation != null) {
            // By a command, because the service cannot take away a value that was not there before.
            quietly(() -> CheckUserService.run(bind(plain), animation.isEmpty()
                    ? "settings delete global " + ANIMATION : "settings put global " + ANIMATION + " " + animation));
            if (!animation.equals(animationScale())) quietly(() -> Tsuyu.putSetting(SETTING_NAMESPACE_GLOBAL, ANIMATION, animation, user, 0));
        }
        quietly(() -> Shizuku.unbindUserService(plain, connection, true));
        quietly(() -> Shizuku.unbindUserService(daemon, connection, true));
        if (!known() && (animation == null || animation.equals(animationScale())) && Shizuku.pingBinder()) left.edit().clear().commit();
    }

    private static void quietly(Step step) {
        try {
            step.run();
        } catch (Throwable tr) {
            Log.w("TsuyuCheck", "clean up", tr);
        }
    }

    /** Empty if it was never set. */
    private String animationScale() {
        String scale = Settings.Global.getString(context.getContentResolver(), ANIMATION);
        return scale == null ? "" : scale;
    }

    private void check(String name, boolean ok, Object detail) {
        check(name, ok ? Status.PASSED : Status.FAILED, detail);
    }

    private void check(String name, Status status, Object detail) {
        if (canceled) throw new CancellationException();
        output.check(group, status, name + " -> " + detail);
    }

    /** For an operation the device does not support, every call has to answer RESULT_UNSUPPORTED instead. */
    private void result(String name, int expected, int actual) {
        boolean offered = ops.isEmpty() || ops.contains(name.split(" ")[0]) || expected == RESULT_INVALID;
        boolean ok = actual == (offered ? expected : RESULT_UNSUPPORTED);
        check(name, !ok ? Status.FAILED : offered ? Status.PASSED : Status.NOT_OFFERED, "result " + actual);
    }

    private boolean installed() {
        return installed(TARGET);
    }

    /** Whether the target is there, also when it is hidden. */
    private boolean known() {
        try {
            return (context.getPackageManager().getApplicationInfo(TARGET, PackageManager.MATCH_UNINSTALLED_PACKAGES).flags
                    & ApplicationInfo.FLAG_INSTALLED) != 0;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private boolean installed(String packageName) {
        try {
            context.getPackageManager().getApplicationInfo(packageName, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private void service() {
        check("binder", Shizuku.pingBinder(), "version " + Shizuku.getVersion());
        check("access", Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED, "uid " + Shizuku.getUid());
    }

    /** Some manufacturers take this right away from adb. Then the service cannot give access to apps as usual. */
    private void rights() {
        int granted = Shizuku.checkRemotePermission("android.permission.GRANT_RUNTIME_PERMISSIONS");
        check("GRANT_RUNTIME_PERMISSIONS", granted == PackageManager.PERMISSION_GRANTED, granted);
    }

    private void commands() throws Exception {
        IBinder service = bind(plain);
        String id = CheckUserService.run(service, "id -u");
        check("id -u", String.valueOf(Shizuku.getUid()).equals(id), id);
        String path = CheckUserService.run(service, "pm path " + context.getPackageName());
        check("pm path", path.startsWith("package:"), path);
    }

    private void extension() {
        Bundle caps = Tsuyu.capabilities();
        // A phone may run another version of Tsuyu than the one this app was built with.
        check("capabilities", caps != null, caps);
        ops = caps != null ? caps.getStringArrayList(CAPABILITY_OPS) : new ArrayList<>();
        output.note("supported: " + ops.size() + " of 14 " + ops);
        check("startInfo", Tsuyu.startInfo() != null, Tsuyu.startInfo());
    }

    private void install() throws Exception {
        check("target APK present", apk.isFile(), apk);
        result("installPackage dry run", TsuyuConstants.RESULT_OK, Tsuyu.installPackage(TARGET, files(apk), user, FLAG_DRY_RUN));
        check("dry run installed nothing", !installed(), installed());
        result("installPackage of another package", RESULT_INVALID, Tsuyu.installPackage("com.example.other", files(apk), user, 0));
        result("installPackage without files", RESULT_INVALID, Tsuyu.installPackage(TARGET, new ParcelFileDescriptor[0], user, 0));
        ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
        result("installPackage from a pipe", RESULT_INVALID, Tsuyu.installPackage(TARGET, new ParcelFileDescriptor[]{pipe[0]}, user, 0));
        pipe[1].close();
        result("installPackage", TsuyuConstants.RESULT_OK, Tsuyu.installPackage(TARGET, files(apk), user, 0));
        check("target installed", installed(), installed());
        result("installPackage again as update", TsuyuConstants.RESULT_OK, Tsuyu.installPackage(TARGET, files(apk), user, 0));
        String installer = installed() ? context.getPackageManager().getInstallerPackageName(TARGET) : null;
        check("checker is installer of record", context.getPackageName().equals(installer), installer);
    }

    private void components() {
        result("setComponentEnabled unknown class", RESULT_INVALID,
                Tsuyu.setComponentEnabled(TARGET, TARGET + ".Nothing", PackageManager.COMPONENT_ENABLED_STATE_DISABLED, user, 0));
        result("setComponentEnabled bad state", RESULT_INVALID, Tsuyu.setComponentEnabled(TARGET, TARGET_RECEIVER, 7, user, 0));
        result("setComponentEnabled off", TsuyuConstants.RESULT_OK,
                Tsuyu.setComponentEnabled(TARGET, TARGET_RECEIVER, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, user, 0));
        if (ops.contains("setComponentEnabled")) {
            int state = context.getPackageManager().getComponentEnabledSetting(new ComponentName(TARGET, TARGET_RECEIVER));
            check("component is off", state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED, state);
        }
        result("setComponentEnabled default", TsuyuConstants.RESULT_OK,
                Tsuyu.setComponentEnabled(TARGET, TARGET_RECEIVER, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, user, 0));
    }

    private void states() {
        result("setAppEnabled off", TsuyuConstants.RESULT_OK, Tsuyu.setAppEnabled(TARGET, false, user, 0));
        result("setAppEnabled on", TsuyuConstants.RESULT_OK, Tsuyu.setAppEnabled(TARGET, true, user, 0));
        result("setPackagesSuspended on", TsuyuConstants.RESULT_OK, Tsuyu.setPackagesSuspended(new String[]{TARGET}, true, user, 0));
        result("setPackagesSuspended off", TsuyuConstants.RESULT_OK, Tsuyu.setPackagesSuspended(new String[]{TARGET}, false, user, 0));
        result("forceStop", TsuyuConstants.RESULT_OK, Tsuyu.forceStop(TARGET, user, 0));
    }

    private void appOps() throws InterruptedException {
        CountDownLatch changed = new CountDownLatch(1);
        ITsuyuEventListener registration = listen(EVENT_APP_OPS, changed);
        try {
            check("addEventListener app ops", registration != null, registration);
            result("setAppOpMode", TsuyuConstants.RESULT_OK, Tsuyu.setAppOpMode("android:run_any_in_background", TARGET, user, AppOpsManager.MODE_IGNORED, 0));
            check("event for the app op", changed.await(10, TimeUnit.SECONDS), "within 10 s");
        } finally {
            if (registration != null) Tsuyu.removeEventListener(EVENT_APP_OPS, registration);
        }
        result("setAppOpMode back", TsuyuConstants.RESULT_OK, Tsuyu.setAppOpMode("android:run_any_in_background", TARGET, user, AppOpsManager.MODE_ALLOWED, 0));
    }

    /** Counts down once an event is about the target. */
    private ITsuyuEventListener listen(int stream, CountDownLatch latch) {
        return Tsuyu.addEventListener(stream, (s, event) -> {
            boolean aboutTarget = TARGET.equals(event.getString(EVENT_PACKAGE));
            // The names of other apps are nobody's business.
            if (aboutTarget) output.note("event " + event);
            if (aboutTarget) latch.countDown();
        });
    }

    @SuppressLint("ApplySharedPref")
    private void animation() {
        left().edit().putString(ANIMATION, animationScale()).commit();
        result("putSetting", TsuyuConstants.RESULT_OK, Tsuyu.putSetting(SETTING_NAMESPACE_GLOBAL, ANIMATION, "1.0", user, 0));
    }

    private void permissions() {
        result("grantRuntimePermission", TsuyuConstants.RESULT_OK, Tsuyu.grantRuntimePermission(TARGET, "android.permission.CAMERA", user, 0));
        result("revokeRuntimePermission", TsuyuConstants.RESULT_OK, Tsuyu.revokeRuntimePermission(TARGET, "android.permission.CAMERA", user, 0));
        result("grantRuntimePermission of Tsuyu's own", RESULT_INVALID,
                Tsuyu.grantRuntimePermission(TARGET, "moe.shizuku.manager.permission.API_V23", user, 0));
    }

    private void hide() {
        result("setAppHidden on", TsuyuConstants.RESULT_OK, Tsuyu.setAppHidden(TARGET, true, user, 0));
        if (ops.contains("setAppHidden")) check("hidden app looks uninstalled", !installed(), installed());
        result("setAppHidden on again", TsuyuConstants.RESULT_OK, Tsuyu.setAppHidden(TARGET, true, user, 0));
        result("setAppHidden off", TsuyuConstants.RESULT_OK, Tsuyu.setAppHidden(TARGET, false, user, 0));
        check("app is back", installed(), installed());
    }

    private void cache() {
        result("clearAppCache", TsuyuConstants.RESULT_OK, Tsuyu.clearAppCache(TARGET, user, 0));
    }

    private void data() {
        result("clearAppData", TsuyuConstants.RESULT_OK, Tsuyu.clearAppData(TARGET, user, 0));
        result("clearAppData of a missing app", RESULT_INVALID, Tsuyu.clearAppData("com.example.missing", user, 0));
    }

    /** With the events while the target goes. */
    private void uninstall() throws InterruptedException {
        ITsuyuEventListener registration = listen(EVENT_PACKAGES, new CountDownLatch(1));
        Bundle caps = Tsuyu.capabilities();
        int[] streams = caps != null ? caps.getIntArray(TsuyuConstants.CAPABILITY_EVENTS) : null;
        boolean events = streams != null && Arrays.stream(streams).anyMatch(stream -> stream == EVENT_PACKAGES);
        try {
            event("addEventListener packages", events, registration != null, registration);
            result("uninstallPackage dry run", TsuyuConstants.RESULT_OK, Tsuyu.uninstallPackage(TARGET, user, FLAG_DRY_RUN));
            check("dry run removed nothing", installed(), installed());
            result("uninstallPackage", TsuyuConstants.RESULT_OK, Tsuyu.uninstallPackage(TARGET, user, 0));
            check("target removed", !installed(TARGET), installed(TARGET));
        } finally {
            if (registration != null) Tsuyu.removeEventListener(EVENT_PACKAGES, registration);
        }
    }

    /** A check of the events, in the middle of a group about something else. */
    private void event(String name, boolean offered, boolean ok, Object detail) {
        Group before = group;
        group = Group.EVENTS;
        check(name, !offered ? Status.NOT_OFFERED : ok ? Status.PASSED : Status.FAILED, detail);
        group = before;
    }

    /** An unbind without removal ends none of them. */
    private void userServices() throws InterruptedException {
        try {
            IBinder first = bind(plain);
            int firstPid = CheckUserService.pid(first);
            check("user service bound", firstPid > 0, "process " + firstPid);
            Shizuku.unbindUserService(plain, connection, false);
            check("user service outlives its unbind", first != null && !ends(first, 2), "after 2 s");
            IBinder second = bind(plain);
            int secondPid = CheckUserService.pid(second);
            check("user service bound again is the same", firstPid > 0 && secondPid == firstPid, "process " + secondPid);
            Shizuku.unbindUserService(plain, connection, true);
            check("removed user service ends", ends(second, 5), "process " + firstPid);
            IBinder kept = bind(daemon);
            int keptPid = CheckUserService.pid(kept);
            check("daemon user service bound", keptPid > 0, "process " + keptPid);
            Shizuku.unbindUserService(daemon, connection, false);
            check("daemon user service outlives its unbind", kept != null && !ends(kept, 2), "after 2 s");
        } finally {
            Shizuku.unbindUserService(daemon, connection, true);
        }
    }

    private Shizuku.UserServiceArgs userService(String tag, boolean daemon) {
        return new Shizuku.UserServiceArgs(new ComponentName(context, CheckUserService.class))
                .tag(tag).processNameSuffix(tag).daemon(daemon);
    }

    /** The binder of the user service, or null if it does not come. */
    private IBinder bind(Shizuku.UserServiceArgs args) throws InterruptedException {
        bound.clear();
        Shizuku.bindUserService(args, connection);
        return bound.poll(30, TimeUnit.SECONDS);
    }

    private static boolean ends(IBinder service, int seconds) throws InterruptedException {
        for (int i = 0; i < seconds * 10 && service != null && service.pingBinder(); i++) Thread.sleep(100);
        return service == null || !service.pingBinder();
    }

    private static ParcelFileDescriptor[] files(File apk) throws Exception {
        return new ParcelFileDescriptor[]{ParcelFileDescriptor.open(apk, ParcelFileDescriptor.MODE_READ_ONLY)};
    }
}
