package org.autoshizu.tecno;
import android.app.Activity;
import android.os.Bundle;
import android.os.Build;
import android.os.PowerManager;
import android.content.Intent;
import android.provider.Settings;
import android.widget.*;
import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {
 private TextView status;
 private final Shizuku.OnBinderReceivedListener received = this::refresh;
 private final Shizuku.OnBinderDeadListener dead = this::refresh;
 private final Shizuku.OnRequestPermissionResultListener permission = (request,result) -> refresh();
 @Override public void onCreate(Bundle state) {
  super.onCreate(state);
  LinearLayout layout = new LinearLayout(this);
  layout.setOrientation(LinearLayout.VERTICAL);
  int p=(int)(20*getResources().getDisplayMetrics().density);
  layout.setPadding(p,p,p,p);
  status=new TextView(this); status.setTextSize(18); layout.addView(status);
  button(layout,"Autorizar AutoShizu",()->{
   try { if(Shizuku.pingBinder() && !Shizuku.isPreV11()) {
    if(Shizuku.checkSelfPermission()!=android.content.pm.PackageManager.PERMISSION_GRANTED) Shizuku.requestPermission(100);
    else refresh();
   } else launch("moe.shizuku.privileged.api"); } catch(RuntimeException e){refresh();}
  });
  button(layout,"Abrir Shizuku / iniciar servicio",()->launch("moe.shizuku.privileged.api"));
  button(layout,"Ajustes de batería",()->open(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)));
  button(layout,"Opciones del programador",()->open(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)));
  button(layout,"Abrir ZArchiver",()->launch("ru.zdevs.zarchiver"));
  button(layout,"Actualizar diagnóstico",this::refresh);
  ScrollView scroll=new ScrollView(this);scroll.addView(layout);setContentView(scroll);
  Shizuku.addBinderReceivedListenerSticky(received);
  Shizuku.addBinderDeadListener(dead);
  Shizuku.addRequestPermissionResultListener(permission);
 }
 private void button(LinearLayout l,String title,Runnable action){Button b=new Button(this);b.setText(title);b.setOnClickListener(v->action.run());l.addView(b);}
 private void open(Intent i){try{startActivity(i);}catch(Exception e){Toast.makeText(this,"Ajuste no disponible",Toast.LENGTH_LONG).show();}}
 private void launch(String pkg){Intent i=getPackageManager().getLaunchIntentForPackage(pkg);if(i!=null)open(i);else Toast.makeText(this,"Aplicación no instalada",Toast.LENGTH_LONG).show();}
 @Override protected void onResume(){super.onResume();refresh();}
 @Override protected void onDestroy(){Shizuku.removeBinderReceivedListener(received);Shizuku.removeBinderDeadListener(dead);Shizuku.removeRequestPermissionResultListener(permission);super.onDestroy();}
 private void refresh(){runOnUiThread(()->{
  if(status==null)return;
  PowerManager pm=getSystemService(PowerManager.class);
  boolean exempt=pm.isIgnoringBatteryOptimizations("moe.shizuku.privileged.api");
  String service="Inactivo o no conectado";
  try{if(Shizuku.pingBinder()){service="Activo";if(Shizuku.checkSelfPermission()==android.content.pm.PackageManager.PERMISSION_GRANTED){int uid=Shizuku.getUid();service+=" / autorizado / UID "+uid+(uid==0?" (root)":uid==2000?" (ADB)":"");}else service+=" / autorización pendiente";}}catch(RuntimeException e){service+=" / diagnóstico no disponible";}
  status.setText("AutoShizu TECNO\n\n"+Build.MANUFACTURER+" "+Build.MODEL+"\nAndroid "+Build.VERSION.RELEASE+" / API "+Build.VERSION.SDK_INT+"\n\nServidor Shizuku: "+service+"\nBatería Shizuku: "+(exempt?"exento":"sin exención estándar")+"\nHiOS puede aplicar restricciones adicionales.\nEl inicio del servidor aún depende de Shizuku.");
 });}
}
