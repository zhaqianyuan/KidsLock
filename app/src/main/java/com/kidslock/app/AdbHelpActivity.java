package com.kidslock.app;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.text.Layout;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

/** 全屏 ADB 帮助页：长命令可换行、只纵向滚动。 */
public class AdbHelpActivity extends AppCompatActivity {
    private static final String EXTRA_TITLE = "title";
    private static final String EXTRA_MESSAGE = "message";

    public static void start(Context context, String title, String message) {
        Intent intent = new Intent(context, AdbHelpActivity.class);
        intent.putExtra(EXTRA_TITLE, title);
        intent.putExtra(EXTRA_MESSAGE, message);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int widthDp = getResources().getConfiguration().screenWidthDp;
        boolean narrow = widthDp > 0 && widthDp < 600;
        int pad = dp(narrow ? 16 : 24);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(getResources().getColor(R.color.settings_bg));

        TextView title = new TextView(this);
        title.setText(getIntent().getStringExtra(EXTRA_TITLE));
        title.setTextColor(getResources().getColor(R.color.text_primary));
        title.setTextSize(narrow ? 20 : 22);
        title.setGravity(Gravity.START);
        root.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        scrollParams.topMargin = dp(16);
        root.addView(scroll, scrollParams);

        TextView body = new TextView(this);
        body.setText(getIntent().getStringExtra(EXTRA_MESSAGE));
        body.setTextColor(getResources().getColor(R.color.text_primary));
        body.setTextSize(narrow ? 13 : 14);
        body.setTypeface(android.graphics.Typeface.MONOSPACE);
        body.setLineSpacing(dp(4), 1f);
        body.setSingleLine(false);
        body.setHorizontallyScrolling(false);
        body.setEllipsize(null);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            body.setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE);
            body.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE);
        }
        scroll.addView(body, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button close = new Button(this);
        close.setText(R.string.action_got_it);
        close.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(
                narrow ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        btnParams.topMargin = dp(16);
        btnParams.gravity = Gravity.END;
        root.addView(close, btnParams);

        setContentView(root);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
