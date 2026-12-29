package com.attendance.tool;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 接收企业微信“用其他应用打开”的报表，调用内置引擎离线计算并展示结果。 */
public class MainActivity extends Activity {
    private static final int PICK_REQUEST = 1;
    private static final String TAG = "Attendance";
    private TextView status;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        Button pick = new Button(this);
        pick.setText("选择考勤报表");
        pick.setOnClickListener(view -> pickFile());
        status = new TextView(this);
        status.setPadding(32, 32, 32, 32);
        status.setText("选择或从企业微信打开一份考勤报表");
        ScrollView scroll = new ScrollView(this);
        scroll.addView(status);
        root.addView(pick);
        root.addView(scroll);
        setContentView(root);
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    /** 处理查看与分享两种入口，企业微信导出后两种方式都可能出现。 */
    private void handleIntent(Intent intent) {
        if (intent == null) {
            return;
        }
        Uri uri = null;
        if (Intent.ACTION_VIEW.equals(intent.getAction())) {
            uri = intent.getData();
        } else if (Intent.ACTION_SEND.equals(intent.getAction())) {
            uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
        }
        if (uri != null) {
            importUri(uri);
        }
    }

    private void pickFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "application/vnd.ms-excel"});
        startActivityForResult(intent, PICK_REQUEST);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_REQUEST && resultCode == RESULT_OK && data != null && data.getData() != null) {
            importUri(data.getData());
        }
    }

    /** 复制到应用私有目录后交给内置引擎，避免直接读取外部 URI。 */
    private void importUri(Uri uri) {
        status.setText("正在导入并计算…");
        executor.execute(() -> {
            try {
                File dir = new File(getFilesDir(), "imports");
                if (!dir.exists() && !dir.mkdirs()) {
                    throw new IllegalStateException("无法创建导入目录");
                }
                // 每次导入使用唯一文件名，并先写临时文件再改名，避免同名覆盖或写坏源文件。
                File target = new File(dir, System.currentTimeMillis() + "_" + safeName(uri));
                File partial = new File(dir, target.getName() + ".part");
                try (InputStream input = getContentResolver().openInputStream(uri);
                     OutputStream output = new FileOutputStream(partial)) {
                    if (input == null) {
                        throw new IllegalStateException("无法读取所选文件");
                    }
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = input.read(buffer)) > 0) {
                        output.write(buffer, 0, read);
                    }
                }
                if (!partial.renameTo(target)) {
                    throw new IllegalStateException("无法保存导入的文件");
                }
                if (!Python.isStarted()) {
                    Python.start(new AndroidPlatform(getApplicationContext()));
                }
                PyObject bridge = Python.getInstance().getModule("bridge");
                File outputRoot = new File(getFilesDir(), "export_report");
                File cacheDir = new File(getFilesDir(), "holidays");
                String json = bridge.callAttr("calculate", target.getAbsolutePath(),
                        outputRoot.getAbsolutePath(), cacheDir.getAbsolutePath()).toString();
                String summary = summarize(json);
                runOnUiThread(() -> status.setText(summary));
            } catch (Exception error) {
                Log.e(TAG, "导入或计算失败", error);
                runOnUiThread(() -> status.setText("计算失败：" + error.getMessage()));
            }
        });
    }

    private String safeName(Uri uri) {
        String segment = uri.getLastPathSegment();
        String name = segment == null ? "report.xlsx" : segment.replaceAll("[^A-Za-z0-9._\\-\\u4e00-\\u9fa5]", "_");
        return name.toLowerCase().endsWith(".xlsx") ? name : name + ".xlsx";
    }

    /** 只展示关键汇总，完整结果仍在导出的 Excel 中。 */
    private String summarize(String json) throws Exception {
        JSONObject payload = new JSONObject(json);
        JSONObject summary = payload.getJSONObject("summary");
        JSONObject employee = payload.getJSONObject("employee");
        JSONObject period = payload.getJSONObject("period");
        StringBuilder text = new StringBuilder();
        text.append(employee.optString("name")).append("（").append(employee.optString("account")).append("）\n");
        text.append(period.optString("startDate")).append(" 至 ").append(period.optString("endDate")).append("\n\n");
        text.append("净剩加班：").append(minutes(summary.optInt("netExtraMinutes"))).append("\n");
        text.append("加班时长：").append(minutes(summary.optInt("extraMinutes"))).append("\n");
        text.append("调休扣减：").append(minutes(summary.optInt("compensatoryLeaveMinutes"))).append("\n");
        text.append("工时不足：").append(minutes(summary.optInt("shortfallMinutes"))).append("\n");
        text.append("餐补：").append(summary.optInt("mealAllowance")).append(" 元\n");
        text.append("待处理：").append(summary.optInt("attentionDayCount")).append(" 天\n\n");
        text.append("导出文件：").append(payload.optString("outputPath"));
        return text.toString();
    }

    private String minutes(int value) {
        int absolute = Math.abs(value);
        return (value < 0 ? "-" : "") + (absolute / 60) + "小时" + String.format("%02d", absolute % 60) + "分钟";
    }
}
