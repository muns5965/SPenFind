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
 final Map<String,String> resolved=new HashMap<>(), classicNames=new HashMap<>(), details=new HashMap<>();
 final Map<String,Integer> classicRssi=new HashMap<>();
 final Set<String> excluded=new HashSet<>();
 boolean unknownOnly=false, receiverRegistered=false;
 BluetoothGatt activeGatt; final ArrayDeque<BluetoothGattCharacteristic> reads=new ArrayDeque<>();
 TextView detailView; long lastListRefresh=0;
 final BroadcastReceiver discoveryReceiver=new BroadcastReceiver(){public void onReceive(Context c,Intent i){
 String action=i.getAction();
 if(BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(action)){status.setText("일반 블루투스 검색 완료");return;}
 BluetoothDevice d=i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);if(d==null)return;
 String a=d.getAddress(), n=i.getStringExtra(BluetoothDevice.EXTRA_NAME);
 if(n==null)try{n=d.getName();}catch(Exception ignored){}
 if(n!=null&&!n.isEmpty()){classicNames.put(a,n);resolved.put(a,n);}
 if(BluetoothDevice.ACTION_FOUND.equals(action)){classicNames.putIfAbsent(a,"이름 없음");short r=i.getShortExtra(BluetoothDevice.EXTRA_RSSI,Short.MIN_VALUE);if(r!=Short.MIN_VALUE)classicRssi.put(a,(int)r);}
 write("classic",a,classicRssi.getOrDefault(a,0),classicNames.getOrDefault(a,"이름 없음"));
 }};
 ToneGenerator tone; Vibrator vibrator; BufferedWriter log; long lastMagLog=0;
 final Runnable tick=new Runnable(){public void run(){refresh(); h.postDelayed(this,500);}};
 @Override public void onCreate(Bundle b){super.onCreate(b);
 sm=(SensorManager)getSystemService(SENSOR_SERVICE); mag=sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
 BluetoothManager bm=(BluetoothManager)getSystemService(BLUETOOTH_SERVICE); adapter=bm==null?null:bm.getAdapter();
 vibrator=(Vibrator)getSystemService(VIBRATOR_SERVICE);
 try{tone=new ToneGenerator(AudioManager.STREAM_MUSIC,60);}catch(Exception ignored){}
 ScrollView scroll=new ScrollView(this); scroll.setFillViewport(true);
 LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(24,32,24,32);scroll.addView(root);setContentView(scroll);
 add(root,"SPenFind · 정밀 검색",26); excluded.addAll(getPreferences(0).getStringSet("excluded",Collections.emptySet()));add(root,Build.MODEL+" | BLE · 자기장 · EMR 진단",15);
 add(root,"BLE 목록은 S펜으로 확인된 장치가 아닙니다. 자기장 변화도 S펜 식별을 보장하지 않습니다.",14);
 status=add(root,"BLE 대기",16);
 button(root,"BLE 검색 시작 / 재검색",()->startScan());button(root,"BLE 검색 중지",()->stopScan());
 button(root,"기존 연결 / 페어링 장치 조회",()->showPaired());paired=add(root,"",14);
 button(root,"일반 블루투스 검색 (이어폰 방식)",()->classicScan());
 chosen=add(root,"선택 장치 없음",18);
 button(root,"선택 장치 이름 / 제조사 직접 조회 (GATT)",()->querySelected());
 button(root,"선택 장치 제외",()->{if(selected!=null){excluded.add(selected);saveExcluded();selected=null;chosen.setText("장치 제외됨");}});
 button(root,"제외 목록 초기화",()->{excluded.clear();saveExcluded();});
 CheckBox filter=new CheckBox(this);filter.setText("이름이 없는 장치만 표시");filter.setOnCheckedChangeListener((v,c)->unknownOnly=c);root.addView(filter);
 detailView=add(root,"장치 정보: 선택 후 조회",14);
 devices=add(root,"검색된 장치를 눌러 선택",14);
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
 void startScan(){if(!allowed()){request();return;}try{if(adapter==null||!adapter.isEnabled()){status.setText("블루투스를 켜세요");return;}stopScan();if(adapter.isDiscovering())adapter.cancelDiscovery();seen.clear();last.clear();scanner=adapter.getBluetoothLeScanner();if(scanner==null){status.setText("BLE 스캐너 없음");return;}scanner.startScan(null,new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),cb);scanning=true;status.setText("BLE 검색 중");}catch(Exception e){status.setText("BLE 오류: "+e.getMessage());}}
 void stopScan(){if(scanning&&scanner!=null){try{scanner.stopScan(cb);}catch(Exception ignored){}}scanning=false;if(status!=null)status.setText("BLE 검색 중지");}
 final ScanCallback cb=new ScanCallback(){@Override public void onScanResult(int t,ScanResult r){runOnUiThread(()->{String a=r.getDevice().getAddress();seen.put(a,r);last.put(a,SystemClock.elapsedRealtime());write("ble",a,r.getRssi(),name(r)+";"+advertisement(r));});}@Override public void onScanFailed(int e){runOnUiThread(()->{scanning=false;status.setText("BLE 검색 실패: "+e);});}};
 String name(ScanResult r){String known=resolved.get(r.getDevice().getAddress());if(known!=null)return known;String n=r.getScanRecord()==null?null:r.getScanRecord().getDeviceName();if(n==null)try{n=r.getDevice().getName();}catch(Exception ignored){}return n==null?"이름 없음":n;}
 void showPaired(){if(!allowed()){request();return;}StringBuilder s=new StringBuilder("페어링 장치 / GATT 연결 장치 (시스템 숨김 장치 제외)\n");try{if(adapter!=null)for(BluetoothDevice d:adapter.getBondedDevices())s.append(d.getName()).append(" ").append(d.getAddress()).append("\n");BluetoothManager bm=(BluetoothManager)getSystemService(BLUETOOTH_SERVICE);for(BluetoothDevice d:bm.getConnectedDevices(BluetoothProfile.GATT))s.append("GATT ").append(d.getName()).append(" ").append(d.getAddress()).append("\n");}catch(Exception e){s.append(e.getMessage());}paired.setText(s);}
 void refresh(){long now=SystemClock.elapsedRealtime();if(now-lastListRefresh>=2000){lastListRefresh=now;
 ArrayList<ScanResult> list=new ArrayList<>(seen.values());list.sort((a,b)->Integer.compare(b.getRssi(),a.getRssi()));
 devices.setText("BLE "+list.size()+"개 / 일반 검색 "+classicNames.size()+"개 / 제외 "+excluded.size()+"개");
 rows.removeAllViews();int count=0;
 for(ScanResult r:list){String a=r.getDevice().getAddress(),n=name(r);if(excluded.contains(a)||(unknownOnly&&!"이름 없음".equals(n)))continue;if(count++>=100)break;
 long age=(now-last.get(a))/1000;button(rows,n+" | "+r.getRssi()+" dBm | "+age+"초 전\n"+a,()->select(a));}
 for(String a:classicNames.keySet()){if(seen.containsKey(a)||excluded.contains(a))continue;String n=classicNames.get(a);if(unknownOnly&&!"이름 없음".equals(n))continue;
 button(rows,n+" | 일반 검색 "+(classicRssi.containsKey(a)?classicRssi.get(a)+" dBm":"RSSI 없음")+"\n"+a,()->select(a));}
 }
 int strength=0;if(selected!=null){ScanResult r=seen.get(selected);if(r!=null&&now-last.get(selected)<10000){chosen.setText("선택: "+name(r)+" / "+r.getRssi()+" dBm");strength=Math.max(0,Math.min(100,(r.getRssi()+100)*2));}else chosen.setText("선택: "+resolved.getOrDefault(selected,selected)+" / 최근 BLE 신호 없음");}
 if(!Float.isNaN(field)){magnetic.setText(String.format(Locale.US,"자기장 %.2f µT\n기준 대비 %+.2f µT",field,delta));if(selected==null)strength=(int)Math.min(100,Math.abs(delta)*5);}
 if(now-hoverAt<600)strength=100;if(strength>8)feedback(strength);}
 void saveExcluded(){getPreferences(0).edit().putStringSet("excluded",new HashSet<>(excluded)).apply();}
 void select(String a){selected=a;ScanResult r=seen.get(a);chosen.setText("선택: "+(r==null?classicNames.getOrDefault(a,a):name(r)));detailView.setText((r==null?"일반 블루투스":advertisement(r))+"\n"+details.getOrDefault(a,""));}
 String hex(byte[] b){if(b==null)return "";StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format(Locale.US,"%02X",x&255));return s.toString();}
 String advertisement(ScanResult r){ScanRecord rec=r.getScanRecord();if(rec==null)return "광고 데이터 없음";
 StringBuilder s=new StringBuilder("connectable="+r.isConnectable()+";UUID="+rec.getServiceUuids());
 android.util.SparseArray<byte[]> m=rec.getManufacturerSpecificData();for(int i=0;i<m.size();i++)s.append(";manufacturer=").append(String.format(Locale.US,"%04X",m.keyAt(i))).append(":").append(hex(m.valueAt(i)));
 for(Map.Entry<android.os.ParcelUuid,byte[]> e:rec.getServiceData().entrySet())s.append(";service=").append(e.getKey()).append(":").append(hex(e.getValue()));
 return s.append(";raw=").append(hex(rec.getBytes())).toString();}
 void classicScan(){if(!allowed()){request();return;}try{if(adapter==null||!adapter.isEnabled()){status.setText("블루투스를 켜세요");return;}stopScan();closeGatt();adapter.cancelDiscovery();status.setText(adapter.startDiscovery()?"일반 블루투스 검색 중 (약 12초)":"일반 검색 시작 실패");}catch(Exception e){status.setText("일반 검색 오류: "+e.getMessage());}}
 UUID uuid(int n){return UUID.fromString(String.format(Locale.US,"0000%04x-0000-1000-8000-00805f9b34fb",n));}
 void querySelected(){if(!allowed()){request();return;}if(selected==null){status.setText("먼저 장치를 선택하세요");return;}
 ScanResult r=seen.get(selected);if(r==null||!r.isConnectable()){status.setText("연결 가능한 BLE 광고가 확인된 장치만 직접 조회할 수 있습니다");return;}
 final String address=selected;
 new AlertDialog.Builder(this).setTitle("장치 정보 조회").setMessage("선택한 장치에만 일시적으로 BLE 연결하여 공개된 이름·제조사·모델을 읽습니다. 페어링이나 설정 변경은 하지 않습니다. 본인 장치 또는 허가받은 장치만 조회하세요.").setNegativeButton("취소",null).setPositiveButton("조회",(d,w)->{
 try{closeGatt();stopScan();adapter.cancelDiscovery();status.setText("GATT 연결 중: "+address);BluetoothGatt g=adapter.getRemoteDevice(address).connectGatt(this,false,gattCallback,BluetoothDevice.TRANSPORT_LE);activeGatt=g;h.postDelayed(()->{if(activeGatt==g){status.setText("GATT 조회 시간 초과");closeGatt();}},15000);}catch(Exception e){status.setText("GATT 오류: "+e.getMessage());closeGatt();}
 }).show();}
 void closeGatt(){BluetoothGatt g=activeGatt;activeGatt=null;reads.clear();if(g!=null){try{g.disconnect();}catch(Exception ignored){}try{g.close();}catch(Exception ignored){}}}
 final BluetoothGattCallback gattCallback=new BluetoothGattCallback(){
 @Override public void onConnectionStateChange(BluetoothGatt g,int statusCode,int state){h.post(()->{if(g!=activeGatt)return;if(statusCode==BluetoothGatt.GATT_SUCCESS&&state==BluetoothProfile.STATE_CONNECTED){status.setText("GATT 서비스 검색 중");if(!g.discoverServices()){status.setText("서비스 검색 시작 실패");closeGatt();}}else{status.setText("GATT 연결 종료 / 코드 "+statusCode);closeGatt();}});}
 @Override public void onServicesDiscovered(BluetoothGatt g,int code){h.post(()->{if(g!=activeGatt)return;if(code!=BluetoothGatt.GATT_SUCCESS){status.setText("서비스 검색 실패: "+code);closeGatt();return;}String a=g.getDevice().getAddress();StringBuilder info=new StringBuilder();for(BluetoothGattService svc:g.getServices())info.append(svc.getUuid()).append(" ");
 details.put(a,"서비스: "+info);write("gatt_services",a,0,info.toString());
 for(int id:new int[]{0x2A00,0x2A29,0x2A24,0x2A27,0x2A01,0x2A19})for(BluetoothGattService svc:g.getServices()){BluetoothGattCharacteristic ch=svc.getCharacteristic(uuid(id));if(ch!=null&&(ch.getProperties()&BluetoothGattCharacteristic.PROPERTY_READ)!=0)reads.add(ch);}
 nextRead(g);});}
 @Override public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic ch,byte[] value,int code){byte[] copy=value.clone();h.post(()->{if(g!=activeGatt)return;String a=g.getDevice().getAddress();if(code==BluetoothGatt.GATT_SUCCESS){String v=(ch.getUuid().equals(uuid(0x2A01))||ch.getUuid().equals(uuid(0x2A19)))?hex(copy):new String(copy,java.nio.charset.StandardCharsets.UTF_8).trim();if(ch.getUuid().equals(uuid(0x2A00))&&!v.isEmpty())resolved.put(a,v);details.put(a,details.getOrDefault(a,"")+"\n"+ch.getUuid()+": "+v);write("gatt_read",a,0,ch.getUuid()+":"+v);}else write("gatt_error",a,code,ch.getUuid().toString());nextRead(g);});}
 @Override public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic ch,int code){if(Build.VERSION.SDK_INT<33){byte[] v=ch.getValue();onCharacteristicRead(g,ch,v==null?new byte[0]:v,code);}}
 };
 void nextRead(BluetoothGatt g){while(!reads.isEmpty()){BluetoothGattCharacteristic c=reads.remove();try{if(g.readCharacteristic(c))return;}catch(Exception ignored){}}String a=g.getDevice().getAddress();status.setText("GATT 조회 완료 (공개 정보만)");if(a.equals(selected))select(a);closeGatt();}
 void feedback(int strength){long now=SystemClock.elapsedRealtime();if(now-lastBeep<Math.max(150,1300-strength*11))return;lastBeep=now;if(sound&&tone!=null)tone.startTone(ToneGenerator.TONE_PROP_BEEP,90);if(vibrate&&vibrator!=null&&vibrator.hasVibrator())vibrator.vibrate(VibrationEffect.createOneShot(70,VibrationEffect.DEFAULT_AMPLITUDE));}
 public void onSensorChanged(SensorEvent e){float x=e.values[0],y=e.values[1],z=e.values[2];field=(float)Math.sqrt(x*x+y*y+z*z);if(Float.isNaN(baseline))baseline=field;delta=field-baseline;long now=SystemClock.elapsedRealtime();if(now-lastMagLog>=200){lastMagLog=now;write("mag","",field,x+";"+y+";"+z+";"+delta);}}
 public void onAccuracyChanged(Sensor s,int a){}
 void write(String type,String id,float val,String extra){if(log==null)return;try{log.write(System.currentTimeMillis()+","+type+",\""+id.replace("\"","\"\"")+"\","+val+",\""+extra.replace("\"","\"\"").replace("\n"," ")+"\"\n");}catch(IOException ignored){}}
 void exportLog(){try{if(log!=null)log.flush();Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.setType("text/csv");i.putExtra(Intent.EXTRA_TITLE,"spenfind-"+System.currentTimeMillis()+".csv");startActivityForResult(i,2);}catch(Exception e){status.setText("저장 오류: "+e);}}
 @Override protected void onActivityResult(int r,int c,Intent data){super.onActivityResult(r,c,data);if(r==2&&c==RESULT_OK&&data!=null)try{if(log!=null)log.flush();try(InputStream in=new FileInputStream(new File(getFilesDir(),"measurements.csv"));OutputStream out=getContentResolver().openOutputStream(data.getData())){byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);}Toast.makeText(this,"CSV 저장 완료",Toast.LENGTH_SHORT).show();}catch(Exception e){status.setText("CSV 오류: "+e);}}
 @Override protected void onResume(){super.onResume();IntentFilter f=new IntentFilter();f.addAction(BluetoothDevice.ACTION_FOUND);f.addAction(BluetoothDevice.ACTION_NAME_CHANGED);f.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);if(Build.VERSION.SDK_INT>=33)registerReceiver(discoveryReceiver,f,Context.RECEIVER_EXPORTED);else registerReceiver(discoveryReceiver,f);receiverRegistered=true;if(mag!=null)sm.registerListener(this,mag,SensorManager.SENSOR_DELAY_GAME);h.post(tick);}
 @Override protected void onPause(){h.removeCallbacks(tick);sm.unregisterListener(this);stopScan();closeGatt();try{if(adapter!=null&&allowed())adapter.cancelDiscovery();}catch(Exception ignored){}if(receiverRegistered){unregisterReceiver(discoveryReceiver);receiverRegistered=false;}try{if(log!=null)log.flush();}catch(IOException ignored){}super.onPause();}
 @Override protected void onDestroy(){if(tone!=null)tone.release();try{if(log!=null)log.close();}catch(IOException ignored){}super.onDestroy();}
}
