package com.kidslock.app;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;

/**
 * 遥控器数字键盘 PIN 弹窗：布局与交互和锁屏页的 PIN 键盘保持一致。
 * 输满 4 位自动校验；校验失败清空重输；返回键取消。
 */
public class PinKeypadDialog extends Dialog {

    /** 返回 true = 校验通过（关闭弹窗）；false = 失败（清空并继续等待）。 */
    public interface OnPinListener {
        boolean onPin(String pin);
    }

    private final String title;
    private final OnPinListener listener;
    private final StringBuilder input = new StringBuilder();
    private TextView tvDots;

    public PinKeypadDialog(Context context, String title, OnPinListener listener) {
        super(context);
        this.title = title;
        this.listener = listener;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setContentView(R.layout.dialog_pin_keypad);
        setCanceledOnTouchOutside(false);

        Window window = getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
        }

        TextView tvTitle = findViewById(R.id.tvPinKeypadTitle);
        if (tvTitle != null && title != null) tvTitle.setText(title);

        tvDots = findViewById(R.id.tvPinKeypadDots);
        updateDots();

        int[] digitIds = {
                R.id.btnKey0, R.id.btnKey1, R.id.btnKey2, R.id.btnKey3, R.id.btnKey4,
                R.id.btnKey5, R.id.btnKey6, R.id.btnKey7, R.id.btnKey8, R.id.btnKey9
        };
        for (int i = 0; i <= 9; i++) {
            final int digit = i;
            findViewById(digitIds[i]).setOnClickListener(v -> onDigit(digit));
        }
        findViewById(R.id.btnKeyClear).setOnClickListener(v -> {
            input.setLength(0);
            updateDots();
        });
        findViewById(R.id.btnKeyCancel).setOnClickListener(v -> dismiss());

        // 默认聚焦中间数字，遥控器方向键即可操作
        View focus = findViewById(R.id.btnKey5);
        if (focus != null) focus.requestFocus();
    }

    @Override
    protected void onStart() {
        super.onStart();
        final View root = findViewById(R.id.pinKeypadRoot);
        if (root != null) {
            root.post(new Runnable() {
                @Override
                public void run() {
                    scaleToScreen(root);
                }
            });
        }
    }

    /** 小屏（手机）：整体等比缩小并同步缩小弹窗，避免数字键盘被裁掉。 */
    private void scaleToScreen(View root) {
        Window window = getWindow();
        if (window == null) return;
        DisplayMetrics dm = getContext().getResources().getDisplayMetrics();
        int screenW = dm.widthPixels;
        int screenH = dm.heightPixels;

        root.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int vw = root.getMeasuredWidth();
        int vh = root.getMeasuredHeight();
        if (vw <= 0 || vh <= 0) return;

        int pad = dp(16);
        float scale = Math.min(1f, Math.min((screenW - pad) / (float) vw,
                (screenH - pad) / (float) vh));
        root.setPivotX(vw / 2f);
        root.setPivotY(vh / 2f);
        root.setScaleX(scale);
        root.setScaleY(scale);

        WindowManager.LayoutParams lp = window.getAttributes();
        lp.width = (int) (vw * scale) + dp(4);
        lp.height = (int) (vh * scale) + dp(4);
        window.setAttributes(lp);
    }

    private int dp(int v) {
        return (int) (v * getContext().getResources().getDisplayMetrics().density);
    }

    private void onDigit(int digit) {
        if (input.length() >= 4) return;
        input.append(digit);
        updateDots();
        if (input.length() == 4) {
            tvDots.postDelayed(this::checkPin, 150);
        }
    }

    private void checkPin() {
        if (!isShowing()) return;
        String pin = input.toString();
        boolean passed = listener != null && listener.onPin(pin);
        if (passed) {
            dismiss();
        } else {
            input.setLength(0);
            updateDots();
        }
    }

    private void updateDots() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            sb.append(i < input.length() ? "●" : "○");
            if (i < 3) sb.append("  ");
        }
        tvDots.setText(sb.toString());
    }
}
