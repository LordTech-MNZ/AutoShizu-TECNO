package org.autoshizu.tecno;

import android.app.Activity;
import android.os.Bundle;
import android.os.Build;
import android.os.PowerManager;
import android.content.Intent;
import android.provider.Settings;
import android.widget.*;
import android.view.ViewGroup;

public class MainActivity extends Activity {
    private TextView status;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int p = (int)(20 * getResources().getDisplayMetrics().density);
        layout.setPadding(p,p,p,p);
        status = new TextView(this);
        status.setTextSize(18);
        layout.addView(status);
        button(layout,"Ajustes de batería", () -> open(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)));
        button(layout,"Opciones del programador", () -> open(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)));
        button(layout,"Abrir Shizuku", () -> launch("moe.shizuku.privileged.api"));
        button(layout,"Abrir ZArchiver", () -> launch("ru.zdevs.zarchiver"));
        button(layout,"Actualizar diagnóstico", this::refresh);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(layout);
        setContentView(scroll);
    }
    private void button(LinearLayout layout,String title,Runnable action) {
        Button b = new Button(this);
        b.setText(title);
        b.setOnClickListener(v -> action.run());
        layout.addView(b);
    }
    private void open(Intent i) {
        try { startActivity(i); } catch(Exception e) { Toast.makeText(this,"Ajuste no disponible",Toast.LENGTH_LONG).show(); }
    }
    private void launch(String pkg) {
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if(i != null) open(i); else Toast.makeText(this,"Aplicación no instalada o no visible",Toast.LENGTH_LONG).show();
    }
    @Override protected void onResume() { super.onResume(); refresh(); }
    private void refresh() {
        PowerManager pm = getSystemService(PowerManager.class);
        boolean exempt = pm.isIgnoringBatteryOptimizations("moe.shizuku.privileged.api");
        status.setText("AutoShizu TECNO — diagnóstico alfa\n\n"+Build.MANUFACTURER+" "+Build.MODEL+"\nAndroid "+Build.VERSION.RELEASE+" / API "+Build.VERSION.SDK_INT+"\nABI: "+String.join(", ",Build.SUPPORTED_ABIS)+"\n\nShizuku: "+(exempt?"exento de optimización estándar":"sin exención estándar de batería")+"\nHiOS puede aplicar restricciones adicionales.\nADB no equivale a root.\nEsta versión no inicia el servidor automáticamente.");
    }
}
