package com.muse.android.tv.utils;

import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.text.InputType;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.muse.android.tv.R;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;

/**
 * 设置页「翻译接口」弹窗（手机、电视共用，壳子现有的 Material 对话框风格；电视用遥控上下选、确认键勾选/输入）。
 * <ul>
 * <li>接口多选列表：内置在前（固定轮询顺序），自定义接口在后（名字前加「自定义：」）；勾选即保存，至少保留一个。</li>
 * <li>「添加自定义接口」「编辑自定义接口」两个按钮；编辑界面里可「测试」「保存」「删除」。</li>
 * </ul>
 */
final class TranslateApiDialog {

    private TranslateApiDialog() {
    }

    static void show(Activity activity, Runnable onChange) {
        List<Translator.Api> table = Translator.table();
        CharSequence[] names = new CharSequence[table.size()];
        boolean[] checked = new boolean[table.size()];
        for (int i = 0; i < table.size(); i++) {
            Translator.Api a = table.get(i);
            names[i] = a.isCustom() ? activity.getString(R.string.translate_custom_prefix) + a.name : a.name;
            checked[i] = Translator.isEnabled(a);
        }
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity).setTitle(R.string.translate_api_title).setMultiChoiceItems(names, checked, (dialog, which, isChecked) -> {
            if (!Translator.setEnabled(table.get(which).key, isChecked)) {
                checked[which] = true;
                ((AlertDialog) dialog).getListView().setItemChecked(which, true);
                Notify.show(R.string.translate_api_keep_one);
                return;
            }
            checked[which] = isChecked;
            if (onChange != null) onChange.run();
        });
        builder.setPositiveButton(R.string.dialog_positive, (dialog, which) -> Translator.resetHealth());
        builder.setNeutralButton(R.string.translate_custom_add, (dialog, which) -> edit(activity, null, onChange));
        if (!Translator.customs().isEmpty()) builder.setNegativeButton(R.string.translate_custom_manage, (dialog, which) -> manage(activity, onChange));
        builder.show();
    }

    /** 「编辑自定义接口」：先选哪一个。 */
    private static void manage(Activity activity, Runnable onChange) {
        List<Translator.Custom> list = Translator.customs();
        CharSequence[] names = new CharSequence[list.size()];
        for (int i = 0; i < list.size(); i++) names[i] = list.get(i).name;
        new MaterialAlertDialogBuilder(activity).setTitle(R.string.translate_custom_manage).setItems(names, (dialog, which) -> edit(activity, list.get(which), onChange)).setNegativeButton(R.string.dialog_negative, (dialog, which) -> show(activity, onChange)).show();
    }

    /** 添加（old == null）或编辑一个自定义接口。保存/删除/取消后回到接口列表。 */
    private static void edit(Activity activity, Translator.Custom old, Runnable onChange) {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity);
        Context ctx = builder.getContext();
        ScrollView scroll = new ScrollView(ctx);
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(ctx, 20);
        box.setPadding(pad, dp(ctx, 8), pad, dp(ctx, 4));
        scroll.addView(box, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        EditText name = field(ctx, box, R.string.translate_custom_name, R.string.translate_custom_name_hint, old == null ? "" : old.name, false);
        EditText url = field(ctx, box, R.string.translate_custom_url, R.string.translate_custom_url_hint, old == null ? "" : old.url, true);
        label(ctx, box, R.string.translate_custom_method);
        RadioGroup method = new RadioGroup(ctx);
        method.setOrientation(LinearLayout.HORIZONTAL);
        RadioButton get = new RadioButton(ctx), post = new RadioButton(ctx);
        get.setId(View.generateViewId());
        post.setId(View.generateViewId());
        get.setText("GET");
        post.setText("POST");
        method.addView(get);
        method.addView(post);
        box.addView(method);
        method.check(old != null && old.isPost() ? post.getId() : get.getId());
        EditText body = field(ctx, box, R.string.translate_custom_body, R.string.translate_custom_body_hint, old == null ? "" : old.body, true);
        EditText ctype = field(ctx, box, R.string.translate_custom_ctype, R.string.translate_custom_ctype_hint, old == null ? "" : old.ctype, false);
        EditText headers = field(ctx, box, R.string.translate_custom_headers, R.string.translate_custom_headers_hint, old == null ? "" : old.headers, true);
        EditText path = field(ctx, box, R.string.translate_custom_path, R.string.translate_custom_path_hint, old == null ? "" : old.path, false);
        CheckBox batch = new CheckBox(ctx);
        batch.setText(R.string.translate_custom_batch);
        batch.setChecked(old != null && old.batch);
        box.addView(batch);
        TextView result = new TextView(ctx);
        result.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        result.setPadding(0, dp(ctx, 6), 0, dp(ctx, 6));
        result.setTextIsSelectable(false);
        box.addView(result);

        AlertDialog dialog = builder.setTitle(old == null ? R.string.translate_custom_add : R.string.translate_custom_edit).setView(scroll).setPositiveButton(R.string.translate_custom_save, null).setNeutralButton(R.string.translate_custom_test, null).setNegativeButton(old == null ? R.string.dialog_negative : R.string.translate_custom_delete, null).create();
        dialog.setOnShowListener(d -> {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
                Translator.Custom c = collect(old, name, url, method.getCheckedRadioButtonId() == post.getId(), body, ctype, headers, path, batch);
                String err = c.validate();
                if (err != null) {
                    result.setText(err);
                    return;
                }
                Translator.saveCustom(c);
                dialog.dismiss();
                if (onChange != null) onChange.run();
                show(activity, onChange);
            });
            dialog.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener(v -> {
                Translator.Custom c = collect(old, name, url, method.getCheckedRadioButtonId() == post.getId(), body, ctype, headers, path, batch);
                String err = c.validate();
                if (err != null) {
                    result.setText(err);
                    return;
                }
                result.setText(R.string.translate_custom_testing);
                Translator.test(c, (ok, message) -> {
                    if (dialog.isShowing()) result.setText((ok ? "✓ " : "✗ ") + message);
                });
            });
            dialog.getButton(DialogInterface.BUTTON_NEGATIVE).setOnClickListener(v -> {
                if (old != null) {
                    Translator.deleteCustom(old.key);
                    if (onChange != null) onChange.run();
                }
                dialog.dismiss();
                show(activity, onChange);
            });
        });
        dialog.show();
    }

    private static Translator.Custom collect(Translator.Custom old, EditText name, EditText url, boolean isPost, EditText body, EditText ctype, EditText headers, EditText path, CheckBox batch) {
        String key = old == null ? Translator.newCustomKey() : old.key;
        return new Translator.Custom(key, text(name), text(url), isPost ? "POST" : "GET", body.getText().toString(), text(ctype), headers.getText().toString(), text(path), batch.isChecked());
    }

    private static String text(EditText e) {
        return e.getText().toString().trim();
    }

    private static void label(Context ctx, LinearLayout box, int res) {
        TextView t = new TextView(ctx);
        t.setText(res);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setPadding(0, dp(ctx, 8), 0, 0);
        box.addView(t);
    }

    private static EditText field(Context ctx, LinearLayout box, int labelRes, int hintRes, String value, boolean multi) {
        label(ctx, box, labelRes);
        EditText e = new EditText(ctx);
        e.setHint(hintRes);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        if (multi) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            e.setMinLines(1);
            e.setMaxLines(4);
        } else {
            e.setSingleLine(true);
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        }
        e.setText(value);
        box.addView(e, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return e;
    }

    private static int dp(Context ctx, int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics());
    }
}
