package com.clothes.counter;

import android.app.AlertDialog;
import android.app.Dialog;
import android.app.DialogFragment;
import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.text.method.DigitsKeyListener;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;

/** 输入和写入目标一起保存；重建后只使用新 Activity，不保留旧页面的回调。 */
public class InputDialog extends DialogFragment {
    private EditText first;
    private EditText second;
    private EditText focused;
    private Bundle stoppedState;

    static Bundle target(String action, long id) {
        Bundle target = new Bundle();
        target.putString("action", action);
        target.putLong("id", id);
        return target;
    }

    static void show(Context c, String title, String hint, String initial,
                     String hint2, String initial2, boolean numeric, Bundle target) {
        Bundle args = new Bundle();
        args.putString("title", title);
        args.putString("hint", hint);
        args.putString("initial", initial);
        args.putString("hint2", hint2);
        args.putString("initial2", initial2);
        args.putBoolean("numeric", numeric);
        args.putBundle("target", target);
        InputDialog dialog = new InputDialog();
        dialog.setArguments(args);
        dialog.show(((MainActivity) c).getFragmentManager(), "input");
    }

    @Override
    public Dialog onCreateDialog(Bundle savedState) {
        Bundle args = getArguments();
        Context c = getActivity();
        LinearLayout box = Ui.col(c);
        int p = Ui.dp(c, 20);
        box.setPadding(p, Ui.dp(c, 2), p, 0);
        first = field(c, args.getString("hint"), args.getBoolean("numeric"));
        first.setText(savedState == null ? args.getString("initial") : savedState.getString("first"));
        box.addView(first);
        if (args.getString("hint2") != null) {
            second = field(c, args.getString("hint2"), false);
            second.setText(savedState == null ? args.getString("initial2") : savedState.getString("second"));
            box.addView(second);
        }
        focused = savedState != null && savedState.getBoolean("secondFocused") && second != null
                ? second : first;
        focused.requestFocus();
        if (savedState == null) {
            first.selectAll();
        } else {
            focused.setSelection(Math.min(savedState.getInt("selectionStart"), focused.length()),
                    Math.min(savedState.getInt("selectionEnd"), focused.length()));
        }
        return new AlertDialog.Builder(c).setTitle(args.getString("title"))
                .setView(box).setPositiveButton("确定", null).setNegativeButton("取消", null).create();
    }

    private EditText field(Context c, String hint, boolean numeric) {
        EditText field = new EditText(c);
        field.setLayoutParams(Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        field.setHint(hint);
        field.setTextSize(16);
        field.setInputType(numeric ? InputType.TYPE_CLASS_NUMBER : InputType.TYPE_CLASS_TEXT);
        if (numeric) field.setKeyListener(DigitsKeyListener.getInstance(false, false));
        field.setSingleLine(true);
        return field;
    }

    @Override
    public void onStart() {
        super.onStart();
        stoppedState = null;
        AlertDialog dialog = (AlertDialog) getDialog();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String a = first.getText().toString().trim();
            String b = second == null ? "" : second.getText().toString().trim();
            if (a.isEmpty() && !getArguments().getBoolean("numeric")) {
                Ui.toast(getActivity(), second == null ? "内容不能为空" : "货号不能为空");
                return;
            }
            if (((MainActivity) getActivity()).submitInput(getArguments().getBundle("target"), a, b)) {
                Ui.hideKeyboard(getActivity(), first);
                dismiss();
            }
        });
        focused.requestFocus();
        focused.post(() -> {
            if (isAdded()) Ui.showKeyboard(getActivity(), focused);
        });
    }

    @Override
    public void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (stoppedState != null) state.putAll(stoppedState);
        else saveDraft(state);
    }

    @Override
    public void onStop() {
        // Android 9 起可能先 onStop 再保存状态；弹窗隐藏前先记住焦点和选区。
        stoppedState = new Bundle();
        saveDraft(stoppedState);
        super.onStop();
    }

    private void saveDraft(Bundle state) {
        state.putString("first", first.getText().toString());
        if (second != null) state.putString("second", second.getText().toString());
        focused = second != null && second.hasFocus() ? second : first;
        state.putBoolean("secondFocused", focused == second);
        state.putInt("selectionStart", Math.max(0, focused.getSelectionStart()));
        state.putInt("selectionEnd", Math.max(0, focused.getSelectionEnd()));
    }
}
