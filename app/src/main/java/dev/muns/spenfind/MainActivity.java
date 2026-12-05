package dev.muns.spenfind;
import android.app.*;
import android.os.*;
import android.Manifest;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.hardware.*;
import android.media.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.io.*;
import java.text.*;

public class MainActivity extends Activity implements SensorEventListener {
 SensorManager sm; Sensor mag; BluetoothAdapter adapter; BluetoothLeScanner scanner;
 TextView status, magnetic, hover, devices, paired, chosen; LinearLayout rows;
 final Map<String,ScanResult> seen=new HashMap<>(); final Map<String,Long> last=new HashMap<>();
 final Handler h=new Handler(Looper.getMainLooper()); boolean scanning=false, sound=false, vibrate=false;
 String selected=null; float baseline=Float.NaN, field=Float.NaN, delta=0; long hoverAt=0,lastBeep=0;
 ToneGenerator tone; Vibrator vibrator; BufferedWriter log; long lastMagLog=0;
 final Runnable tick=new Runnable(){public void run(){refresh(); h.postDelayed(this,500);}};
 @Override public void onCreate(Bundle b){super.onCreate(b);
 sm=(SensorManager)getSystemService(SENSOR_SERVICE); mag=sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
 BluetoothManager bm=(BluetoothManager)getSystemService(BLUETOOTH_SERVICE); adapter=bm==null?null:bm.getAdapter();
 vibrator=(Vibrator)getSystemService(VIBRATOR_SERVICE);
 try{tone=new ToneGenerator(AudioManager.STREAM_MUSIC,60);}catch(Exception ignored){}
 ScrollView scroll=new ScrollView(this); scroll.setFillViewport(true);
 LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(24,32,24,32);scroll.addView(root);setContentView(scroll);
 add(root,"SPenFind v0.0.1",26);add(root,Build.MODEL+" | BLE · 자기장 · EMR 진단",15);
 add(root,"BLE 목록은 S펜으로 확인된 장치가 아닙니다. 자기장 변화도 S펜 식별을 보장하지 않습니다.",14);
 status=add(root,"BLE 대기",16);
 button(root,"BLE 검색 시작 / 재검색",()->startScan());button(root,"BLE 검색 중지",()->stopScan());
 button(root,"기존 연결 / 페어링 장치 조회",()->showPaired());paired=add(root,"",14);
 chosen=add(root,"선택 장치 없음",18);devices=add(root,"검색된 장치를 눌러 선택",14);
 rows=new LinearLayout(this);rows.setOrientation(1);root.addView(rows);
 magnetic=add(root,"자기장 센서 대기",20);button(root,"현재 위치 기준값 보정",()->{baseline=field;delta=0;write("baseline","",field,"");});
 hover=add(root,"EMR: 화면 위에 S펜을 가까이 대세요",18);
 TextView area=add(root,"EMR 탐지 영역\n화면 앞쪽을 S펜에 접근시키세요",20);area.setGravity(Gravity.CENTER);area.setMinHeight(260);area.setBackgroundColor(0xffdddddd);
 area.setOnHoverListener((v,e)->{if(e.getToolType(0)==MotionEvent.TOOL_TYPE_STYLUS||e.getToolType(0)==MotionEvent.TOOL_TYPE_ERASER){if(e.getActionMasked()!=MotionEvent.ACTION_HOVER_EXIT){hoverAt=SystemClock.elapsedRealtime();hover.setText("EMR: S펜 호버 감지");write("hover","",e.getX(),Float.toString(e.getY()));feedback(100);}else hover.setText("EMR: 범위 벗어남");}return true;});
 CheckBox s=new CheckBox(this);s.setText("경고음");s.setOnCheckedChangeListener((v,c)->sound=c);root.addView(s);
 CheckBox vv=new CheckBox(this);vv.setText("진동");vv.setOnCheckedChangeListener((v,c)->vibrate=c);root.addView(vv);
 button(root,"CSV 로그 저장 및 공유",()->exportLog());
 try{log=new BufferedWriter(new FileWriter(new File(getFilesDir(),"measurements.csv"),true));write("session",Build.MODEL,0,"");}catch(IOException e){status.setText("로그 오류: "+e);}
 if(mag==null)magnetic.setText("자기장 센서 없음");
 }
 TextView add(LinearLayout root,String s,int size){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setPadding(0,12,0,12);root.addView(t);return t;}
 void button(LinearLayout root,String s,Runnable r){Button b=new Button(this);b.setText(s);b.setOnClickListener(v->r.run());root.addView(b);}
 boolean allowed(){return checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)==PackageManager.PERMISSION_GRANTED&&checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED;}
 void request(){requestPermissions(new String[]{Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT,Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},1);}
 @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(r==1&&allowed())startScan();}
 void startScan(){if(!allowed()){request();return;}try{if(adapter==null||!adapter.isEnabled()){status.setText("블루투스를 켜세요");return;}stopScan();seen.clear();last.clear();scanner=adapter.getBluetoothLeScanner();if(scanner==null){status.setText("BLE 스캐너 없음");return;}scanner.startScan(null,new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),cb);scanning=true;status.setText("BLE 검색 중");}catch(Exception e){status.setText("BLE 오류: "+e.getMessage());}}
 void stopScan(){if(scanning&&scanner!=null){try{scanner.stopScan(cb);}catch(Exception ignored){}}scanning=false;if(status!=null)status.setText("BLE 검색 중지");}
 final ScanCallback cb=new ScanCallback(){@Override public void onScanResult(int t,ScanResult r){runOnUiThread(()->{String a=r.getDevice().getAddress();seen.put(a,r);last.put(a,SystemClock.elapsedRealtime());write("ble",a,r.getRssi(),name(r));});}@Override public void onScanFailed(int e){runOnUiThread(()->{scanning=false;status.setText("BLE 검색 실패: "+e);});}};
 String name(ScanResult r){String n=r.getScanRecord()==null?null:r.getScanRecord().getDeviceName();if(n==null)try{n=r.getDevice().getName();}catch(Exception ignored){}return n==null?"이름 없음":n;}
 void showPaired(){if(!allowed()){request();return;}StringBuilder s=new StringBuilder("페어링 장치 / GATT 연결 장치 (시스템 숨김 장치 제외)\n");try{if(adapter!=null)for(BluetoothDevice d:adapter.getBondedDevices())s.append(d.getName()).append(" ").append(d.getAddress()).append("\n");BluetoothManager bm=(BluetoothManager)getSystemService(BLUETOOTH_SERVICE);for(BluetoothDevice d:bm.getConnectedDevices(BluetoothProfile.GATT))s.append("GATT ").append(d.getName()).append(" ").append(d.getAddress()).append("\n");}catch(Exception e){s.append(e.getMessage());}paired.setText(s);}
 void refresh(){long now=SystemClock.elapsedRealtime();ArrayList<ScanResult> list=new ArrayList<>(seen.values());list.sort((a,b)->Integer.compare(b.getRssi(),a.getRssi()));devices.setText("BLE 장치 "+list.size()+"개 (최근 10초 신호만 유효)");rows.removeAllViews();int count=0;for(ScanResult r:list){if(count++>=25)break;String a=r.getDevice().getAddress();long age=(now-last.get(a))/1000;button(rows,name(r)+" | "+r.getRssi()+" dBm | "+age+"초 전\n"+a,()->{selected=a;chosen.setText("선택: "+name(r));});}
 int strength=0;if(selected!=null){ScanResult r=seen.get(selected);if(r!=null&&now-last.get(selected)<10000){chosen.setText("선택: "+name(r)+" / "+r.getRssi()+" dBm");strength=Math.max(0,Math.min(100,(r.getRssi()+100)*2));}else chosen.setText("선택 장치: 최근 신호 없음");}
 if(!Float.isNaN(field)){magnetic.setText(String.format(Locale.US,"자기장 %.2f µT\n기준 대비 %+.2f µT",field,delta));if(selected==null)strength=(int)Math.min(100,Math.abs(delta)*5);}
 if(now-hoverAt<600)strength=100;if(strength>8)feedback(strength);}
 void feedback(int strength){long now=SystemClock.elapsedRealtime();if(now-lastBeep<Math.max(150,1300-strength*11))return;lastBeep=now;if(sound&&tone!=null)tone.startTone(ToneGenerator.TONE_PROP_BEEP,90);if(vibrate&&vibrator!=null&&vibrator.hasVibrator())vibrator.vibrate(VibrationEffect.createOneShot(70,VibrationEffect.DEFAULT_AMPLITUDE));}
 public void onSensorChanged(SensorEvent e){float x=e.values[0],y=e.values[1],z=e.values[2];field=(float)Math.sqrt(x*x+y*y+z*z);if(Float.isNaN(baseline))baseline=field;delta=field-baseline;long now=SystemClock.elapsedRealtime();if(now-lastMagLog>=200){lastMagLog=now;write("mag","",field,x+";"+y+";"+z+";"+delta);}}
 public void onAccuracyChanged(Sensor s,int a){}
 void write(String type,String id,float val,String extra){if(log==null)return;try{log.write(System.currentTimeMillis()+","+type+",\""+id.replace("\"","\"\"")+"\","+val+",\""+extra.replace("\"","\"\"").replace("\n"," ")+"\"\n");}catch(IOException ignored){}}
 void exportLog(){try{if(log!=null)log.flush();Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.setType("text/csv");i.putExtra(Intent.EXTRA_TITLE,"spenfind-"+System.currentTimeMillis()+".csv");startActivityForResult(i,2);}catch(Exception e){status.setText("저장 오류: "+e);}}
 @Override protected void onActivityResult(int r,int c,Intent data){super.onActivityResult(r,c,data);if(r==2&&c==RESULT_OK&&data!=null)try{if(log!=null)log.flush();try(InputStream in=new FileInputStream(new File(getFilesDir(),"measurements.csv"));OutputStream out=getContentResolver().openOutputStream(data.getData())){byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);}Toast.makeText(this,"CSV 저장 완료",Toast.LENGTH_SHORT).show();}catch(Exception e){status.setText("CSV 오류: "+e);}}
 @Override protected void onResume(){super.onResume();if(mag!=null)sm.registerListener(this,mag,SensorManager.SENSOR_DELAY_GAME);h.post(tick);}
 @Override protected void onPause(){h.removeCallbacks(tick);sm.unregisterListener(this);stopScan();try{if(log!=null)log.flush();}catch(IOException ignored){}super.onPause();}
 @Override protected void onDestroy(){if(tone!=null)tone.release();try{if(log!=null)log.close();}catch(IOException ignored){}super.onDestroy();}
}
