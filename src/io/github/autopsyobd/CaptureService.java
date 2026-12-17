package io.github.autopsyobd;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only screen capture. Shows a small floating "AUT" button. A tap reads the text visible on the current
 * screen into memory; a long press opens the capture review. It never clicks, types or changes anything,
 * and it skips password and editable fields.
 */
public class CaptureService extends AccessibilityService {
    private static final int MAX_NODES = 3000;
    private static final int MAX_DEPTH = 60;
    private static final long LONG_PRESS_MS = 700;

    private WindowManager wm;
    private TextView button;
    private WindowManager.LayoutParams lp;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        addButton();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Nothing is read until the person taps the button.
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public boolean onUnbind(Intent intent) {
        removeButton();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        removeButton();
        super.onDestroy();
    }

    private void addButton() {
        if (button != null) return;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        button = new TextView(this);
        button.setText("AUT");
        button.setTextSize(14);
        button.setTextColor(Color.WHITE);
        button.setBackgroundColor(0xDD1565C0);
        button.setPadding(28, 20, 28, 20);
        lp = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = 12;
        lp.y = 160;
        button.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private int startX, startY;
            private long downTime;
            private boolean dragged;

            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startX = lp.x;
                        startY = lp.y;
                        downTime = System.currentTimeMillis();
                        dragged = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                        if (dragged || Math.abs(dx) > 16 || Math.abs(dy) > 16) {
                            dragged = true;
                            lp.x = startX + (int) dx;
                            lp.y = startY + (int) dy;
                            try {
                                wm.updateViewLayout(button, lp);
                            } catch (RuntimeException ex) {
                                // button was removed while dragging
                            }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!dragged) {
                            if (System.currentTimeMillis() - downTime >= LONG_PRESS_MS) openReview();
                            else capture();
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });
        try {
            wm.addView(button, lp);
        } catch (RuntimeException e) {
            button = null;
        }
    }

    private void removeButton() {
        if (button == null) return;
        try {
            wm.removeView(button);
        } catch (RuntimeException e) {
            // already gone
        }
        button = null;
    }

    private void say(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private void openReview() {
        Intent i = new Intent(this, MainActivity.class);
        i.putExtra("review", true);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
    }

    private void capture() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            say("AUTopsy: nothing to read on this screen.");
            return;
        }
        CharSequence pkg = root.getPackageName();
        String source = pkg == null ? "unknown" : pkg.toString();
        if (source.equals(getPackageName())) {
            root.recycle();
            say("AUTopsy: open the scan tool first, then tap AUT.");
            return;
        }
        List<ScreenText.Item> items = new ArrayList<>();
        Map<String, Integer> classes = new LinkedHashMap<>();
        int[] tally = new int[3]; // elements, with text, label-only
        collect(root, items, 0, classes, tally);
        root.recycle();
        List<String> lines = ScreenText.lines(items);
        String text = ScreenText.join(lines);
        if (text.isEmpty()) {
            say("AUTopsy: no readable text here. It may be drawn as an image.");
            return;
        }
        int count = CaptureStore.add(source, text);
        int codes = ScreenParse.codes(text).size();
        String structure = ScreenStructure.summary(classes, tally[0], tally[1], tally[2], codes);
        ProbeLog.section("screen:" + count, "Screen " + count + " structure (" + source + ")", structure);
        ProbeLog.fact("route.screen", "Reading the scan tool's screens (AUT button)", "last capture: " + tally[1] + " text elements of " + tally[0]
            + ", " + codes + " trouble codes recognized", ScreenStructure.readable(tally[1]));
        say("AUTopsy: captured screen " + count + " (" + lines.size() + " rows). Long-press AUT to review.");
    }

    private void collect(AccessibilityNodeInfo n, List<ScreenText.Item> out, int depth, Map<String, Integer> classes, int[] tally) {
        if (n == null || depth > MAX_DEPTH || out.size() > MAX_NODES) return;
        tally[0]++;
        CharSequence cn = n.getClassName();
        String cls = cn == null ? "unknown" : cn.toString();
        Integer have = classes.get(cls);
        classes.put(cls, have == null ? 1 : have + 1);
        if (n.isVisibleToUser() && !n.isPassword() && !n.isEditable()) {
            CharSequence t = n.getText();
            if (t == null || t.length() == 0) {
                if (n.getContentDescription() != null && n.getContentDescription().length() > 0) tally[2]++;
            } else {
                tally[1]++;
                Rect r = new Rect();
                n.getBoundsInScreen(r);
                out.add(new ScreenText.Item(t.toString(), r.top, r.bottom, r.left));
            }
        }
        int kids = n.getChildCount();
        for (int i = 0; i < kids; i++) {
            AccessibilityNodeInfo c = n.getChild(i);
            if (c != null) {
                collect(c, out, depth + 1, classes, tally);
                c.recycle();
            }
        }
    }
}
