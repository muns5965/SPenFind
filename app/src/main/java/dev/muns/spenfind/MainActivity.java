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
 final Set<String> excludedVendors=new HashSet<>();
 final Map<String,String> gattManufacturers=new HashMap<>(), gattNames=new HashMap<>();
 TextView vendorSummary,targetStatus; EditText targetInput; String target=""; boolean targetOnly=false, targetFound=false, retryTarget=false, targetConnected=false, active=false, rssiPending=false;
 BluetoothGatt targetGatt; long targetAttempt=0,targetSignalAt=0; int targetRssi=-127; String targetState="대기", targetSource=""; long retryAt=0, connectAt=0, rssiSequence=0, targetFailures=0, targetSuccesses=0; boolean scanStarted=false; String scanState="검색 전"; final Map<String,Long> classicAt=new HashMap<>();
 final Map<String,Double> smooth=new HashMap<>(); final Map<String,ArrayDeque<long[]>> timed=new HashMap<>();
 Radar radar; CheckBox targetFilter;
 final Runnable targetPoll=new Runnable(){public void run(){if(!active||targetGatt==null||!targetConnected)return;if(!rssiPending){try{rssiPending=targetGatt.readRemoteRssi();}catch(Exception e){targetState="RSSI 요청 오류";}if(rssiPending){BluetoothGatt g=targetGatt;long seq=++rssiSequence;h.postDelayed(()->{if(targetGatt==g&&rssiPending&&rssiSequence==seq){targetState="RSSI 응답 시간 초과";targetFailures++;closeTarget();scheduleRetry();}},4000);}}h.postDelayed(this,1000);}};
 final Runnable retryJob=()->{if(active&&retryTarget&&targetGatt==null)connectTarget();};
 class Radar extends View {
 final android.graphics.Paint p=new android.graphics.Paint(3); final Map<String,float[]> hits=new LinkedHashMap<>();
 Radar(){super(MainActivity.this);setContentDescription("신호 강도 레이더, 방향과 거리 미측정");}
 float dp(float n){return n*getResources().getDisplayMetrics().density;}
 @Override protected void onDraw(android.graphics.Canvas c){super.onDraw(c);hits.clear();float w=getWidth(),ht=getHeight(),cx=w/2,cy=ht/2,R=Math.min(w,ht)/2-dp(24);if(R<=0)return;c.drawColor(0xff080f30);
 p.setStyle(android.graphics.Paint.Style.STROKE);p.setColor(0xff435372);p.setStrokeWidth(dp(1));for(int i=1;i<=4;i++)c.drawCircle(cx,cy,R*i/4,p);for(int i=0;i<12;i++){double a=i*Math.PI/6;c.drawLine(cx,cy,cx+R*(float)Math.cos(a),cy+R*(float)Math.sin(a),p);}p.setStyle(android.graphics.Paint.Style.FILL);p.setColor(0xffeeeeee);c.drawCircle(cx,cy,dp(3),p);
 long now=SystemClock.elapsedRealtime();ArrayList<String> addresses=new ArrayList<>(seen.keySet());if(targetSignalAt>0&&!addresses.contains(target)&&!target.isEmpty())addresses.add(target);Collections.sort(addresses);addresses.sort(Comparator.comparingInt(a->(wacom(a,seen.get(a))||samePrefix(a,seen.get(a)))?1:0));if(addresses.remove(target))addresses.add(target);
 for(String a:addresses){ScanResult sr=seen.get(a);boolean isTarget=isTarget(a);if(!isTarget&&(sr==null||!visible(sr)))continue;long ts=last.getOrDefault(a,0L);if(isTarget)ts=Math.max(ts,targetSignalAt);long age=now-ts;if(age>30000)continue;Double val=smooth.get(a);if(val==null)continue;
 float radius=R*(float)(0.14+0.86*Math.max(0,Math.min(1,(-val-30)/70)));double ang=(Integer.toUnsignedLong(a.hashCode())%360)*Math.PI/180;float x=cx+radius*(float)Math.cos(ang),y=cy+radius*(float)Math.sin(ang);float d=dp(isTarget?12:6);
 p.setColor(val>=-60?0xff86ef42:val>=-80?0xffffd43b:0xffff7135);p.setAlpha(age>10000?95:255);
 if(isTarget){android.graphics.Path diamond=new android.graphics.Path();diamond.moveTo(x,y-d);diamond.lineTo(x+d,y);diamond.lineTo(x,y+d);diamond.lineTo(x-d,y);diamond.close();c.drawPath(diamond,p);p.setAlpha(255);p.setColor(0xff38e8ff);p.setStyle(android.graphics.Paint.Style.STROKE);p.setStrokeWidth(dp(2.5f));c.drawPath(diamond,p);p.setStyle(android.graphics.Paint.Style.FILL);}else if(wacom(a,sr)||samePrefix(a,sr)){p.setColor(0xffe879f9);p.setStyle(android.graphics.Paint.Style.STROKE);p.setStrokeWidth(dp(2));c.drawCircle(x,y,d+dp(3),p);p.setStyle(android.graphics.Paint.Style.FILL);c.drawCircle(x,y,d/2,p);}else if(sr!=null&&samsung(sr))c.drawCircle(x,y,d,p);else if(sr!=null&&!vendorKeys(a,sr).contains("U")){android.graphics.Path tri=new android.graphics.Path();tri.moveTo(x,y-d);tri.lineTo(x+d,y+d);tri.lineTo(x-d,y+d);tri.close();c.drawPath(tri,p);}else c.drawRect(x-d,y-d,x+d,y+d,p);
 p.setAlpha(255);if(isTarget||a.equals(selected)){p.setColor(isTarget?0xff38e8ff:0xffffffff);p.setStyle(android.graphics.Paint.Style.STROKE);p.setStrokeWidth(dp(2));c.drawCircle(x,y,d+dp(4),p);p.setStyle(android.graphics.Paint.Style.FILL);}
 p.setTextAlign(android.graphics.Paint.Align.CENTER);if(isTarget){String label="S PEN "+Math.round(val)+" dBm"+(age>10000?" (이전)":"");p.setTextSize(dp(12));p.setFakeBoldText(true);float half=p.measureText(label)/2+dp(5);float lx=Math.max(half,Math.min(w-half,x));float ly=Math.min(ht-dp(23),y+dp(32));if(ly<y+dp(22))ly=y-dp(23);p.setColor(0xff080f30);c.drawRoundRect(lx-half,ly-dp(14),lx+half,ly+dp(4),dp(4),dp(4),p);p.setColor(0xff38e8ff);c.drawText(label,lx,ly,p);p.setFakeBoldText(false);}else{p.setColor(0xffffffff);p.setTextSize(dp(10));String label=displayName(a);if(label.equals("이름 없음"))label=a.substring(Math.max(0,a.length()-5));float limit=dp(a.equals(selected)?140:84);if(p.measureText(label)>limit){int end=p.breakText(label,true,limit-p.measureText("…"),null);if(end>0&&Character.isHighSurrogate(label.charAt(end-1)))end--;label=label.substring(0,end)+"…";}float half=p.measureText(label)/2+dp(2);float lx=Math.max(half,Math.min(w-half,x));c.drawText(label,lx,y+dp(19),p);}hits.put(a,new float[]{x,y});
 }p.setTextAlign(android.graphics.Paint.Align.CENTER);p.setTextSize(dp(11));p.setColor(0xffb9c6df);c.drawText("RSSI 강도 · 방향/거리 미측정",cx,ht-dp(6),p);}
 @Override public boolean onTouchEvent(MotionEvent e){if(e.getAction()==MotionEvent.ACTION_DOWN)return true;if(e.getAction()==MotionEvent.ACTION_UP){String best=null;float bd=dp(28);for(Map.Entry<String,float[]> en:hits.entrySet()){float[] xy=en.getValue();float d=(float)Math.hypot(e.getX()-xy[0],e.getY()-xy[1]);if(d<bd||(isTarget(en.getKey())&&d<=bd)){bd=d;best=en.getKey();}}float[] targetHit=hits.get(target);if(targetHit!=null&&Math.hypot(e.getX()-targetHit[0],e.getY()-targetHit[1])<=dp(18))best=target;if(best!=null){select(best);refresh();invalidate();}performClick();return true;}return true;}
 @Override public boolean performClick(){super.performClick();return true;}
 }
 String prefix(String a){return a!=null&&a.length()>=8?a.substring(0,8).toUpperCase(Locale.US):"";}
 int addressType(ScanResult r){if(r==null||Build.VERSION.SDK_INT<35)return -1;try{return ((Number)BluetoothDevice.class.getMethod("getAddressType").invoke(r.getDevice())).intValue();}catch(Exception e){return -1;}}
 boolean wacom(String a,ScanResult r){return addressType(r)!=1&&Arrays.asList("00:13:C2","28:8E:B9","44:68:0C","4C:96:8A","68:A8:E1","88:4A:70","BC:06:2D","E8:A8:48").contains(prefix(a));}
 boolean samePrefix(String a,ScanResult r){return !target.isEmpty()&&addressType(r)!=1&&prefix(target).equals(prefix(a));}
 String ouiLabel(String a,ScanResult r){int t=addressType(r);return (t==1?"임의 주소 사용 · 주소로 업체 확인 불가":(t==0?"고정 공개 주소":"주소 유형 미확인")+(wacom(a,r)?" / 와콤 주소 대역과 일치 (S펜 후보)":samePrefix(a,r)?" / 등록 S펜과 주소 앞부분 일치 (후보)":" / 등록된 주소 대역과 일치하지 않음"));}
 boolean isTarget(String a){return !target.isEmpty()&&target.equalsIgnoreCase(a);}
 void targetSample(String a,int value,String source){if(!isTarget(a))return;targetSignalAt=SystemClock.elapsedRealtime();targetRssi=value;targetSource=source;if(!targetFound){targetFound=true;write("target_found",a,value,source);if(sound&&tone!=null)tone.startTone(ToneGenerator.TONE_PROP_ACK,250);if(vibrate&&vibrator!=null&&vibrator.hasVibrator())vibrator.vibrate(VibrationEffect.createOneShot(250,VibrationEffect.DEFAULT_AMPLITUDE));} }
 void saveTarget(){String a=targetInput.getText().toString().trim().toUpperCase(Locale.US);if(!BluetoothAdapter.checkBluetoothAddress(a)){targetInput.setError("MAC 주소 형식: AA:BB:CC:DD:EE:FF");return;}stopTarget();target=a;targetSignalAt=0;targetRssi=-127;targetSource="";targetFound=false;targetAttempt=0;targetFailures=0;targetSuccesses=0;getPreferences(0).edit().putString("targetMac",target).apply();targetState="등록됨";select(target);lastListRefresh=0;write("target_registered",target,0,"");}
 void stopTarget(){retryTarget=false;retryAt=0;h.removeCallbacks(retryJob);closeTarget();targetState="중지";}
 void closeTarget(){h.removeCallbacks(targetPoll);BluetoothGatt g=targetGatt;targetGatt=null;targetConnected=false;rssiPending=false;if(g!=null){try{g.disconnect();}catch(Exception ignored){}try{g.close();}catch(Exception ignored){}}}
 void scheduleRetry(){h.removeCallbacks(retryJob);if(active&&retryTarget){retryAt=SystemClock.elapsedRealtime()+10000;h.postDelayed(retryJob,10000);}else retryAt=0;}
 void startTarget(){if(target.isEmpty()){targetInput.setError("주소를 먼저 등록하세요");return;}select(target);if(!allowed()){request();return;}new AlertDialog.Builder(this).setTitle("등록 S펜 직접 연결").setMessage("본인 S펜에만 일시 연결하고 RSSI를 읽습니다. 시스템 에어 액션 연결과 충돌할 수 있습니다. 페어링 변경은 하지 않습니다.").setNegativeButton("취소",null).setPositiveButton("시작",(d,w)->{cancelAuto();closeGatt();retryTarget=true;targetAttempt=0;targetFailures=0;targetSuccesses=0;connectTarget();}).show();}
 void connectTarget(){if(!active||!allowed()||target.isEmpty()||targetGatt!=null)return;try{if(adapter==null||!adapter.isEnabled()){targetState="블루투스 꺼짐";scheduleRetry();return;}adapter.cancelDiscovery();retryAt=0;connectAt=SystemClock.elapsedRealtime();targetAttempt++;targetState="직접 연결 시도 "+targetAttempt;write("target_connect",target,0,targetState);BluetoothGatt g=adapter.getRemoteDevice(target).connectGatt(this,false,targetCallback,BluetoothDevice.TRANSPORT_LE);targetGatt=g;if(g==null){targetState="연결 객체 없음";targetFailures++;scheduleRetry();return;}h.postDelayed(()->{if(targetGatt==g&&!targetConnected){targetState="연결 시간 초과";targetFailures++;write("target_connect_error",target,0,targetState);closeTarget();scheduleRetry();}},15000);}catch(Exception e){targetState="연결 오류: "+e.getMessage();targetFailures++;write("target_connect_error",target,0,targetState);closeTarget();scheduleRetry();}}
 final BluetoothGattCallback targetCallback=new BluetoothGattCallback(){
 @Override public void onConnectionStateChange(BluetoothGatt g,int code,int state){h.post(()->{if(g!=targetGatt)return;if(code==BluetoothGatt.GATT_SUCCESS&&state==BluetoothProfile.STATE_CONNECTED){targetConnected=true;targetSuccesses++;targetState="GATT 연결됨 · RSSI 대기";write("target_connected",target,0,"");h.removeCallbacks(targetPoll);h.post(targetPoll);}else{targetState="연결 종료 / 코드 "+code;targetFailures++;write("target_connect_error",target,code,"state="+state);closeTarget();scheduleRetry();}});}
 @Override public void onReadRemoteRssi(BluetoothGatt g,int rssi,int code){h.post(()->{if(g!=targetGatt)return;rssiPending=false;if(code==BluetoothGatt.GATT_SUCCESS){targetState="RSSI 반복 측정 중";recordRssi(target,rssi);targetSample(target,rssi,"GATT");write("target_rssi",target,rssi,"GATT");}else{targetState="RSSI 오류 "+code;write("target_rssi_error",target,code,"");}});}
 };
 String trend(String a){ArrayDeque<long[]> q=timed.get(a);if(q==null)return "측정 대기";long now=SystemClock.elapsedRealtime();double recent=0,older=0;int nr=0,no=0;for(long[] v:q){long age=now-v[0];if(age<=2500){recent+=v[1];nr++;}else if(age<=6000){older+=v[1];no++;}}if(nr<2||no<2)return "추세 측정 중";double d=recent/nr-older/no;return d>=4?"↑ 신호 강해짐":d<=-4?"↓ 신호 약해짐":"신호 변화 작음";}


 boolean ouiOnly=false; boolean unknownOnly=false, receiverRegistered=false, samsungOnly=false, connectableOnly=false, hideKnown=false, groupAds=false;
 final Map<String,ArrayDeque<Integer>> history=new HashMap<>();
 final Map<String,long[]> stats=new HashMap<>();
 final Map<String,String> gattStatus=new HashMap<>();
 RssiGraph graph; TextView statsView;
 class RssiGraph extends View {
 final android.graphics.Paint paint=new android.graphics.Paint(3);
 RssiGraph(){super(MainActivity.this);}
 @Override protected void onDraw(android.graphics.Canvas c){super.onDraw(c);float w=getWidth(), h=getHeight();paint.setColor(0xff64748b);paint.setTextSize(28);for(int db=-100;db<=-30;db+=10){float y=12+(h-38)*(-30-db)/70f;paint.setStrokeWidth(1);c.drawLine(70,y,w-10,y,paint);c.drawText(""+db,2,y+8,paint);}
 ArrayDeque<Integer> q=history.get(selected);if(q==null||q.isEmpty())return;paint.setColor(0xff15803d);paint.setStrokeWidth(4);float px=0,py=0;int i=0;for(int db:q){float x=70+(w-80)*i/Math.max(1,q.size()-1),y=12+(h-38)*(-30-Math.max(-100,Math.min(-30,db)))/70f;if(i>0)c.drawLine(px,py,x,y,paint);px=x;py=y;i++;}if(i==1)c.drawCircle(px,py,5,paint);
 }}

 BluetoothGatt activeGatt; boolean autoEnabled=false,autoInFlight=false; long autoNextAt=0; int autoOk=0,autoFail=0; String autoAddress=""; final Set<String> autoAllowed=new HashSet<>(),autoAttempted=new HashSet<>(); TextView autoStatus; CheckBox autoCheck; final ArrayDeque<BluetoothGattCharacteristic> reads=new ArrayDeque<>();
 TextView detailView,radarInfo,radarScanStatus; Button radarStart,radarStop; long scanAt=0; long lastListRefresh=0;
 final BroadcastReceiver discoveryReceiver=new BroadcastReceiver(){public void onReceive(Context c,Intent i){
 String action=i.getAction();
 if(BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(action)){status.setText("일반 블루투스 검색 완료");return;}
 BluetoothDevice d=i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);if(d==null)return;
 String a=d.getAddress(), n=i.getStringExtra(BluetoothDevice.EXTRA_NAME);
 if(n==null)try{n=d.getName();}catch(Exception ignored){}
 if(n!=null&&!n.isEmpty()){classicNames.put(a,n);if(!gattNames.containsKey(a))resolved.put(a,n);}
 if(BluetoothDevice.ACTION_FOUND.equals(action)){classicNames.putIfAbsent(a,"이름 없음");short r=i.getShortExtra(BluetoothDevice.EXTRA_RSSI,Short.MIN_VALUE);if(r!=Short.MIN_VALUE){classicRssi.put(a,(int)r);classicAt.put(a,SystemClock.elapsedRealtime());}}
 write("classic",a,classicRssi.getOrDefault(a,0),classicNames.getOrDefault(a,"이름 없음"));
 }};
 ToneGenerator tone; Vibrator vibrator; BufferedWriter log; long lastMagLog=0;
 final Runnable tick=new Runnable(){public void run(){refresh(); h.postDelayed(this,500);}};
 @Override public void onCreate(Bundle b){super.onCreate(b);loadCompanyIds();
 sm=(SensorManager)getSystemService(SENSOR_SERVICE); mag=sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
 BluetoothManager bm=(BluetoothManager)getSystemService(BLUETOOTH_SERVICE); adapter=bm==null?null:bm.getAdapter();
 vibrator=(Vibrator)getSystemService(VIBRATOR_SERVICE);
 try{tone=new ToneGenerator(AudioManager.STREAM_MUSIC,60);}catch(Exception ignored){}
 ScrollView scroll=new ScrollView(this); scroll.setFillViewport(true);
 LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(24,32,24,32);scroll.addView(root);setContentView(scroll);
 add(root,"SPenFind · 정밀 검색",26); excluded.addAll(getPreferences(0).getStringSet("excluded",Collections.emptySet()));excludedVendors.addAll(getPreferences(0).getStringSet("excludedVendors",Collections.emptySet()));add(root,Build.MODEL+" | BLE · 자기장 · EMR 진단",15);
 add(root,"BLE 목록은 S펜으로 확인된 장치가 아닙니다. 자기장 변화도 S펜 식별을 보장하지 않습니다.",14);
 status=add(root,"BLE 대기",16);
 target=getPreferences(0).getString("targetMac","");
 add(root,"S펜 MAC 주소 집중 탐색",20);targetInput=new EditText(this);targetInput.setSingleLine(true);targetInput.setHint("AA:BB:CC:DD:EE:FF");targetInput.setText(target);root.addView(targetInput);
 button(root,"MAC 주소 등록 / 저장",()->saveTarget());
 targetStatus=add(root,"등록 S펜: 대기",16);
 button(root,"등록 S펜 BLE 검색",()->{if(target.isEmpty()){targetInput.setError("주소를 먼저 등록하세요");return;}select(target);targetOnly=true;targetFilter.setChecked(true);startScan();});
 button(root,"등록 S펜 직접 연결 / RSSI 반복 측정",()->startTarget());button(root,"직접 연결 및 재시도 중지",()->stopTarget());
 targetFilter=new CheckBox(this);targetFilter.setText("등록 주소만 표시");targetFilter.setOnCheckedChangeListener((v,checked)->{targetOnly=checked;lastListRefresh=0;});root.addView(targetFilter);
 radarScanStatus=add(root,"BLE 검색 전",16);
 LinearLayout radarControls=new LinearLayout(this);radarControls.setOrientation(LinearLayout.HORIZONTAL);root.addView(radarControls);
 radarStart=new Button(this);radarStart.setText("BLE 검색 시작");radarStart.setOnClickListener(v->startScan());radarControls.addView(radarStart,new LinearLayout.LayoutParams(0,-2,1));
 radarStop=new Button(this);radarStop.setText("검색 중지");radarStop.setEnabled(false);radarStop.setOnClickListener(v->stopScan());radarControls.addView(radarStop,new LinearLayout.LayoutParams(0,-2,1));
 autoCheck=new CheckBox(this);autoCheck.setText("허용한 장치 자동 정보 조회 (검색 10초 후)");root.addView(autoCheck);autoCheck.setOnCheckedChangeListener((v,c)->{autoEnabled=c;if(c){autoNextAt=SystemClock.elapsedRealtime()+10000;}else cancelAuto();});
 button(root,"자동 조회할 내 장치 선택",()->chooseAutoDevices());autoStatus=add(root,"자동 조회 꺼짐",14);
 radar=new Radar();root.addView(radar,new LinearLayout.LayoutParams(-1,(int)(340*getResources().getDisplayMetrics().density)));
 add(root,"◆ 큰 청색 테두리 마름모: 등록 S펜 (주소 일치) / 분홍 이중 원: 와콤 또는 등록 S펜과 주소 앞부분이 같은 장치 (S펜 후보) / 원: 삼성 / 삼각형: 기타 업체 / 사각형: 미확인. 등록 S펜은 다른 장치와 겹쳐도 앞에 표시합니다. 중심에 가까울수록 신호가 강합니다. 실제 위치나 방향은 아닙니다.",13);
 add(root,"레이더 선택 장치",20);
 chosen=add(root,"선택 장치 없음",18);
 radarInfo=add(root,"레이더 또는 목록에서 장치를 선택하세요.",14);
 statsView=add(root,"선택 장치 RSSI 통계",16);graph=new RssiGraph();root.addView(graph,new LinearLayout.LayoutParams(-1,220));
 button(root,"선택 장치 이름 / 제조사 직접 조회 (GATT)",()->querySelected());
 button(root,"선택 장치 제외",()->{if(selected!=null&&!isTarget(selected)){excluded.add(selected);saveExcluded();selected=null;chosen.setText("장치 제외됨");}});
 detailView=add(root,"장치 정보: 선택 후 조회",14);
 button(root,"기존 연결 / 페어링 장치 조회",()->showPaired());paired=add(root,"",14);
 button(root,"일반 블루투스 검색 (이어폰 방식)",()->classicScan());
 button(root,"제외 목록 초기화",()->{excluded.clear();saveExcluded();});
 check(root,"이름이 없는 장치만 표시",c->unknownOnly=c);
 check(root,"삼성전자 제조사 ID 장치만 표시 (S펜 확정 아님)",c->samsungOnly=c);
 vendorSummary=add(root,"제조사 목록: 검색 후 표시",15);
 button(root,"제조사 / 서비스 업체 목록 및 제외 설정",()->vendorDialog());
 button(root,"제조사 제외 설정 초기화",()->{excludedVendors.clear();saveVendors();lastListRefresh=0;});
 check(root,"S펜과 유사한 MAC 주소의 장치만 표시",c->{ouiOnly=c;lastListRefresh=0;});
 check(root,"블루투스 연결이 가능한 장치만 표시",c->connectableOnly=c);
 check(root,"이어폰·가전 등 확인된 다른 기기 숨기기",c->hideKnown=c);
 check(root,"동일한 신호 데이터를 가진 장치 묶어 표시",c->groupAds=c);
 button(root,"S펜 후보 탐색 모드",()->{unknownOnly=true;samsungOnly=false;hideKnown=true;connectableOnly=false;groupAds=true;lastListRefresh=0;status.setText("후보 모드: 미확인 장치 중심 (S펜 판정 아님)");syncFilters();});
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
 final ArrayList<CheckBox> filters=new ArrayList<>();
 void check(LinearLayout root,String label,java.util.function.Consumer<Boolean> action){CheckBox c=new CheckBox(this);c.setText(label);c.setOnCheckedChangeListener((v,b)->{action.accept(b);lastListRefresh=0;});filters.add(c);root.addView(c);}
 void syncFilters(){boolean[] values={unknownOnly,samsungOnly,connectableOnly,hideKnown,groupAds};for(int i=0;i<filters.size();i++)filters.get(i).setChecked(values[i]);}
 void button(LinearLayout root,String s,Runnable r){Button b=new Button(this);b.setText(s);b.setOnClickListener(v->r.run());root.addView(b);}
 boolean allowed(){return checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)==PackageManager.PERMISSION_GRANTED&&checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED;}
 void request(){requestPermissions(new String[]{Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT,Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},1);}
 @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(r==1&&allowed())startScan();}
 void startScan(){cancelAuto();autoAttempted.clear();autoOk=0;autoFail=0;if(!allowed()){request();return;}try{if(adapter==null||!adapter.isEnabled()){scanState="블루투스를 켜세요";status.setText("블루투스를 켜세요");return;}stopScan();if(adapter.isDiscovering())adapter.cancelDiscovery();seen.clear();last.clear();history.keySet().removeIf(a->!isTarget(a));stats.keySet().removeIf(a->!isTarget(a));smooth.keySet().removeIf(a->!isTarget(a));timed.keySet().removeIf(a->!isTarget(a));scanner=adapter.getBluetoothLeScanner();if(scanner==null){scanState="BLE 스캐너 없음";status.setText("BLE 스캐너 없음");return;}scanner.startScan(null,new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),cb);scanning=true;scanAt=SystemClock.elapsedRealtime();autoNextAt=scanAt+10000;scanStarted=true;scanState="검색 중";lastListRefresh=0;status.setText("BLE 검색 중");}catch(Exception e){scanning=false;scanState="검색 오류: "+e.getMessage();status.setText("BLE 오류: "+e.getMessage());}}
 void stopScan(){cancelAuto();if(scanning&&scanner!=null){try{scanner.stopScan(cb);}catch(Exception ignored){}}scanning=false;scanState=scanStarted?"검색 중지":"검색 전";if(status!=null)status.setText("BLE 검색 중지");}
 final ScanCallback cb=new ScanCallback(){@Override public void onScanResult(int t,ScanResult r){runOnUiThread(()->{String a=r.getDevice().getAddress();seen.put(a,r);last.put(a,SystemClock.elapsedRealtime());recordRssi(a,r.getRssi());targetSample(a,r.getRssi(),"광고");write("ble",a,r.getRssi(),name(r)+";"+advertisement(r));});}@Override public void onScanFailed(int e){runOnUiThread(()->{scanning=false;scanState="검색 실패 코드 "+e;status.setText("BLE 검색 실패: "+e);});}};
 String displayName(String a){if(isTarget(a))return "등록 S펜";String n=gattNames.getOrDefault(a,resolved.get(a));if(n!=null&&!n.trim().isEmpty()&&!n.equals("이름 없음"))return n;ScanResult sr=seen.get(a);if(sr!=null){n=name(sr);if(!n.equals("이름 없음")&&!n.trim().isEmpty())return n;}n=classicNames.get(a);return n==null||n.trim().isEmpty()?"이름 없음":n;}
 String name(ScanResult r){String known=gattNames.get(r.getDevice().getAddress());if(known==null)known=resolved.get(r.getDevice().getAddress());if(known!=null)return known;String n=r.getScanRecord()==null?null:r.getScanRecord().getDeviceName();if(n==null)try{n=r.getDevice().getName();}catch(Exception ignored){}return n==null?"이름 없음":n;}
 void showPaired(){if(!allowed()){request();return;}StringBuilder s=new StringBuilder("페어링 장치 / GATT 연결 장치 (시스템 숨김 장치 제외)\n");try{if(adapter!=null)for(BluetoothDevice d:adapter.getBondedDevices())s.append(d.getName()).append(" ").append(d.getAddress()).append("\n");BluetoothManager bm=(BluetoothManager)getSystemService(BLUETOOTH_SERVICE);for(BluetoothDevice d:bm.getConnectedDevices(BluetoothProfile.GATT))s.append("GATT ").append(d.getName()).append(" ").append(d.getAddress()).append("\n");}catch(Exception e){s.append(e.getMessage());}paired.setText(s);}
 void recordRssi(String a,int rssi){long now=SystemClock.elapsedRealtime();Double prev=smooth.get(a);smooth.put(a,prev==null?(double)rssi:prev*0.80+rssi*0.20);ArrayDeque<long[]> tm=timed.computeIfAbsent(a,k->new ArrayDeque<>());tm.add(new long[]{now,rssi});while(!tm.isEmpty()&&(now-tm.peek()[0]>7000||tm.size()>500))tm.removeFirst();ArrayDeque<Integer> q=history.computeIfAbsent(a,k->new ArrayDeque<>());q.add(rssi);while(q.size()>120)q.removeFirst();long[] st=stats.computeIfAbsent(a,k->new long[]{0,0,-127});st[0]++;st[1]+=rssi;st[2]=Math.max(st[2],rssi);}
 final Map<Integer,String> companyIds=new HashMap<>();
 void loadCompanyIds(){try(BufferedReader reader=new BufferedReader(new InputStreamReader(getAssets().open("company_ids.tsv"),java.nio.charset.StandardCharsets.UTF_8))){String line;while((line=reader.readLine())!=null){int tab=line.indexOf('\t');if(tab>0)companyIds.put(Integer.parseInt(line.substring(0,tab)),line.substring(tab+1));}}catch(Exception e){android.util.Log.w("SPenFind","Company database load failed",e);}}
 String manufacturer(int id){switch(id){case 0x0075:return "Samsung";case 0x004c:return "Apple";case 0x0006:return "Microsoft";case 0x00e0:return "Google";case 0x00c4:return "LG전자";case 0xffff:return "업체 미확인 (예약 번호)";default:return companyIds.getOrDefault(id,String.format(Locale.US,"ID %04X",id));}}
 String asciiUuid(UUID u){String v=u.toString().replace("-","");StringBuilder out=new StringBuilder();for(int i=0;i<v.length();i+=2){int c=Integer.parseInt(v.substring(i,i+2),16);if(c<32||c>126)return "";out.append((char)c);}String text=out.toString();return text.matches(".*[A-Za-z]{4,}.*")?text:"";}
 String serviceOwner(UUID u){String v=u.toString();if(!v.endsWith("-0000-1000-8000-00805f9b34fb")||!v.startsWith("0000"))return "";switch(v.substring(4,8)){case "fffd":return "FIDO Alliance";case "fddf":return "Harman";case "fe2c":case "fcf1":case "fef3":return "Google";default:return "";}}
 boolean samsung(ScanResult r){ScanRecord rec=r.getScanRecord();return rec!=null&&rec.getManufacturerSpecificData(0x0075)!=null;}
 String identity(ScanResult r){ScanRecord rec=r.getScanRecord();if(rec==null)return "광고 없음";Set<String> labels=new LinkedHashSet<>();android.util.SparseArray<byte[]> m=rec.getManufacturerSpecificData();if(m!=null)for(int i=0;i<m.size();i++)labels.add("제조사 "+manufacturer(m.keyAt(i)));if(rec.getServiceUuids()!=null)for(ParcelUuid u:rec.getServiceUuids()){String owner=serviceOwner(u.getUuid());if(!owner.isEmpty())labels.add("서비스 "+owner);}if(rec.getServiceData()!=null)for(ParcelUuid u:rec.getServiceData().keySet()){String owner=serviceOwner(u.getUuid());if(!owner.isEmpty())labels.add("서비스 "+owner);}return (labels.isEmpty()?"업체 미확인":String.join(" / ",labels))+(r.isConnectable()?" / 연결 가능":" / 연결을 받지 않는 신호")+" / "+ouiLabel(r.getDevice().getAddress(),r);}
 boolean knownOther(String n){String v=n.toLowerCase(Locale.ROOT);if(v.contains("s pen")||v.contains("spen")||v.contains("s펜"))return false;return v.contains("watch")||v.contains("buds")||v.contains("washer")||v.contains("airpurifier")||v.contains("air purifier")||v.contains("mini led")||v.contains("genie")||v.contains("headphone")||v.contains("speaker")||v.contains("galaxy tab")||v.contains("earbuds");}
 Set<String> vendorKeys(String a,ScanResult r){
 Set<String> keys=new TreeSet<>();
 if(r!=null){ScanRecord rec=r.getScanRecord();if(rec!=null){
 android.util.SparseArray<byte[]> m=rec.getManufacturerSpecificData();
 if(m!=null)for(int i=0;i<m.size();i++)keys.add("M:"+String.format(Locale.US,"%04X",m.keyAt(i)));
 if(rec.getServiceUuids()!=null)for(ParcelUuid u:rec.getServiceUuids()){String owner=serviceOwner(u.getUuid());if(!owner.isEmpty())keys.add("S:"+owner);}
 if(rec.getServiceData()!=null)for(ParcelUuid u:rec.getServiceData().keySet()){String owner=serviceOwner(u.getUuid());if(!owner.isEmpty())keys.add("S:"+owner);}
 }}
 if(wacom(a,r))keys.add("O:Wacom");else if(samePrefix(a,r))keys.add("O:등록 주소 대역");
 String g=gattManufacturers.get(a);if(g!=null&&!g.isEmpty())keys.add("G:"+g);
 if(keys.isEmpty())keys.add("U");return keys;
 }
 String vendorLabel(String key){if(key.startsWith("O:"))return "MAC 주소 대역 후보: "+(key.equals("O:Wacom")?"와콤":key.substring(2));if(key.equals("U"))return "제조사 / 서비스 업체 미확인";if(key.startsWith("M:"))return "제조사 ID: "+manufacturer(Integer.parseInt(key.substring(2),16))+" (0x"+key.substring(2)+")";if(key.startsWith("S:"))return "서비스 등록 업체: "+key.substring(2);return "GATT 제조사: "+key.substring(2);}
 boolean vendorExcluded(String a,ScanResult r){for(String key:vendorKeys(a,r))if(excludedVendors.contains(key))return true;return false;}
 Map<String,Integer> vendorCounts(){Map<String,Integer> result=new TreeMap<>();Set<String> addresses=new HashSet<>(seen.keySet());addresses.addAll(classicNames.keySet());for(String a:addresses)for(String key:vendorKeys(a,seen.get(a)))result.put(key,result.getOrDefault(key,0)+1);for(String k:excludedVendors)result.putIfAbsent(k,0);return result;}
 void saveVendors(){getPreferences(0).edit().putStringSet("excludedVendors",new HashSet<>(excludedVendors)).apply();write("vendor_filter","",excludedVendors.size(),String.join(";",excludedVendors));if(selected!=null&&!isTarget(selected)&&vendorExcluded(selected,seen.get(selected))){selected=null;chosen.setText("선택 장치가 제조사 필터로 제외됨");detailView.setText("장치 정보: 선택 후 조회");}lastListRefresh=0;}
 void vendorDialog(){Map<String,Integer> counts=vendorCounts();if(counts.isEmpty()){new AlertDialog.Builder(this).setMessage("먼저 블루투스를 검색하세요.").setPositiveButton("확인",null).show();return;}
 ArrayList<String> keys=new ArrayList<>(counts.keySet());String[] labels=new String[keys.size()];boolean[] checked=new boolean[keys.size()];Set<String> pending=new HashSet<>(excludedVendors);
 for(int i=0;i<keys.size();i++){String k=keys.get(i);labels[i]=vendorLabel(k)+" · "+counts.get(k)+"개 주소";checked[i]=pending.contains(k);}
 new AlertDialog.Builder(this).setTitle("제조사 / 서비스 업체 제외 (체크하면 숨김)").setMultiChoiceItems(labels,checked,(d,i,b)->{if(b)pending.add(keys.get(i));else pending.remove(keys.get(i));}).setNegativeButton("취소",null).setPositiveButton("적용",(d,w)->{excludedVendors.clear();excludedVendors.addAll(pending);saveVendors();}).show();}
 boolean visible(ScanResult r){String a=r.getDevice().getAddress(),n=name(r);return isTarget(a)||(!targetOnly&&(!ouiOnly||wacom(a,r)||samePrefix(a,r))&&!excluded.contains(a)&&!vendorExcluded(a,r)&&(!unknownOnly||"이름 없음".equals(n))&&(!samsungOnly||samsung(r))&&(!connectableOnly||r.isConnectable())&&(!hideKnown||!knownOther(n)));}
 String fingerprint(ScanResult r){ScanRecord rec=r.getScanRecord();return rec==null?"":hex(rec.getBytes());}
 String signalStatus(String a,long now){long t=last.getOrDefault(a,0L);if(isTarget(a))t=Math.max(t,targetSignalAt);if(t>0){long age=(now-t)/1000;return (age>=10?"이전 신호":"최근 신호")+" "+age+"초 전 / "+Math.round(smooth.getOrDefault(a,0.0))+" dBm";}if(classicRssi.containsKey(a))return "일반 검색 "+classicRssi.get(a)+" dBm ("+(now-classicAt.getOrDefault(a,now))/1000+"초 전) · BLE 미측정";if(isTarget(a)&&targetConnected)return "GATT 연결됨 · "+(rssiPending?"RSSI 응답 대기":targetState);if(isTarget(a)&&retryTarget)return "BLE RSSI 미수신 · "+targetState;if(scanning)return "BLE 검색 중 · 아직 신호 미수신";return "BLE 미측정 · "+scanState;}
 void refresh(){long now=SystemClock.elapsedRealtime();autoTick(now);if(radarScanStatus!=null){radarScanStatus.setText("BLE: "+scanState+" · 발견 "+seen.size()+"개"+(scanning?" · "+(now-scanAt)/1000+"초":""));radarStart.setText(scanning?"BLE 재검색":"BLE 검색 시작");radarStop.setEnabled(scanning);}if(now-lastListRefresh>=2000){lastListRefresh=now;
 ArrayList<ScanResult> list=new ArrayList<>(seen.values());list.sort((a,b)->Integer.compare(b.getRssi(),a.getRssi()));
 devices.setText("BLE "+list.size()+"개 / 일반 검색 "+classicNames.size()+"개 / 개별 제외 "+excluded.size()+"개");
 Map<String,Integer> counts=vendorCounts();StringBuilder vs=new StringBuilder("제조사 / 서비스 업체 목록 (주소 수, 중복 가능)");for(Map.Entry<String,Integer> e:counts.entrySet())vs.append("\n").append(excludedVendors.contains(e.getKey())?"[제외] ":"").append(vendorLabel(e.getKey())).append(" · ").append(e.getValue()).append("개");vendorSummary.setText(vs.toString());
 rows.removeAllViews();int count=0;Set<String> used=new HashSet<>();
 for(ScanResult r:list){if(!visible(r))continue;String a=r.getDevice().getAddress(),n=name(r),fp=fingerprint(r);if(groupAds&&!isTarget(a)&&!fp.isEmpty()&&!used.add(fp))continue;if(count++>=100)break;
 long age=(now-last.get(a))/1000;ArrayList<String> matches=new ArrayList<>();if(groupAds&&!fp.isEmpty())for(ScanResult other:list)if(visible(other)&&fp.equals(fingerprint(other)))matches.add(other.getDevice().getAddress());
 long[] st=stats.get(a);String stat=st==null?"":String.format(Locale.US," / 평균 %.1f / 최대 %d",(double)st[1]/st[0],st[2]);
 button(rows,n+" | "+r.getRssi()+" dBm | "+age+"초 전"+stat+"\n"+identity(r)+"\n"+a+(matches.size()>1?" / 동일 신호 데이터 "+matches.size()+"주소":""),()->{if(matches.size()>1)new AlertDialog.Builder(this).setTitle("신호 데이터가 같은 장치 (동일 기기인지는 미확인)").setItems(matches.toArray(new String[0]),(d,i)->select(matches.get(i))).show();else select(a);});}
 for(String a:classicNames.keySet()){if(seen.containsKey(a)||(!isTarget(a)&&(targetOnly||(ouiOnly&&!wacom(a,null)&&!samePrefix(a,null))||excluded.contains(a)||vendorExcluded(a,null)||samsungOnly||connectableOnly)))continue;String n=displayName(a);if(!isTarget(a)&&((unknownOnly&&!"이름 없음".equals(n))||(hideKnown&&knownOther(n))))continue;
 button(rows,n+" | 일반 검색 "+(classicRssi.containsKey(a)?classicRssi.get(a)+" dBm":"RSSI 정보 미제공")+"\n"+a,()->select(a));}
 }
 int strength=0;
 if(selected!=null){ScanResult r=seen.get(selected);boolean targetFresh=isTarget(selected)&&targetSignalAt>0&&now-targetSignalAt<10000;boolean scanFresh=r!=null&&visible(r)&&now-last.getOrDefault(selected,0L)<10000;
 if(targetFresh||scanFresh){double v=smooth.getOrDefault(selected,(double)(targetFresh?targetRssi:r.getRssi()));chosen.setText("선택: "+displayName(selected)+" / "+Math.round(v)+" dBm (평활) · "+trend(selected));strength=Math.max(0,Math.min(100,(int)((v+100)*2)));}else chosen.setText("선택: "+displayName(selected)+" / "+signalStatus(selected,now));}
 if(targetStatus!=null){String signal=target.isEmpty()?"주소 등록 필요":signalStatus(target,now);String phase=retryAt>0&&retryTarget?"재시도 대기 "+Math.max(0,(retryAt-now+999)/1000)+"초 · "+targetState:targetGatt!=null&&!targetConnected?"연결 요청 "+Math.min(15,(now-connectAt)/1000)+"/15초":targetState;targetStatus.setText("등록 주소: "+(target.isEmpty()?"없음":target)+"\nBLE: "+scanState+" · "+seen.size()+"개 주소\n직접 연결: "+phase+"\n시도 "+targetAttempt+" / 연결 성공 "+targetSuccesses+" / 오류 "+targetFailures+"\n"+signal+(targetSignalAt>0?" · "+targetSource:""));}
 if(scanning||retryTarget)getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
 if(radarInfo!=null){if(selected==null){radarInfo.setText("레이더 또는 목록에서 장치를 선택하세요.");detailView.setText("장치 정보: 선택 후 조회");}else{ScanResult sr=seen.get(selected);String label=displayName(selected);radarInfo.setText(label+"\nMAC: "+selected+"\n"+(sr==null?"BLE 신호 정보 없음\n"+ouiLabel(selected,null):identity(sr))+"\n"+signalStatus(selected,now)+(gattManufacturers.containsKey(selected)?"\nGATT 제조사: "+gattManufacturers.get(selected):""));}}
 if(radar!=null)radar.invalidate();
 long[] st=stats.get(selected);statsView.setText(st==null?(selected==null?"장치를 선택하세요":signalStatus(selected,now)):String.format(Locale.US,"RSSI 평균 %.1f dBm / 최대 %d dBm / %d회 (이번 검색)",(double)st[1]/st[0],st[2],st[0]));graph.invalidate();
 if(!Float.isNaN(field)){magnetic.setText(String.format(Locale.US,"자기장 %.2f µT\n기준 대비 %+.2f µT",field,delta));if(selected==null&&!targetOnly)strength=(int)Math.min(100,Math.abs(delta)*5);}
 if(!targetOnly&&now-hoverAt<600)strength=100;if(strength>8)feedback(strength);}
 void saveExcluded(){getPreferences(0).edit().putStringSet("excluded",new HashSet<>(excluded)).apply();}
 void select(String a){selected=a;ScanResult r=seen.get(a);chosen.setText("선택: "+displayName(a));detailView.setText((r==null?"BLE 광고 정보 없음":identity(r)+"\n"+advertisement(r))+"\n"+details.getOrDefault(a,"")+"\n"+gattStatus.getOrDefault(a,""));}
 String hex(byte[] b){if(b==null)return "";StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format(Locale.US,"%02X",x&255));return s.toString();}
 String advertisement(ScanResult r){ScanRecord rec=r.getScanRecord();if(rec==null)return "광고 데이터 없음";
 StringBuilder s=new StringBuilder("connectable="+r.isConnectable()+";UUID="+rec.getServiceUuids());
 android.util.SparseArray<byte[]> m=rec.getManufacturerSpecificData();for(int i=0;i<m.size();i++)s.append(";manufacturer=").append(String.format(Locale.US,"%04X",m.keyAt(i))).append(":").append(hex(m.valueAt(i)));
 if(rec.getServiceData()!=null)for(Map.Entry<android.os.ParcelUuid,byte[]> e:rec.getServiceData().entrySet())s.append(";service=").append(e.getKey()).append(":").append(hex(e.getValue()));
 return s.append(";raw=").append(hex(rec.getBytes())).toString();}
 void classicScan(){if(!allowed()){request();return;}try{if(adapter==null||!adapter.isEnabled()){status.setText("블루투스를 켜세요");return;}stopScan();closeGatt();adapter.cancelDiscovery();status.setText(adapter.startDiscovery()?"일반 블루투스 검색 중 (약 12초)":"일반 검색 시작 실패");}catch(Exception e){status.setText("일반 검색 오류: "+e.getMessage());}}
 UUID uuid(int n){return UUID.fromString(String.format(Locale.US,"0000%04x-0000-1000-8000-00805f9b34fb",n));}
 void cancelAuto(){if(autoInFlight){autoInFlight=false;autoAddress="";closeGatt();}}
 void chooseAutoDevices(){ArrayList<String> items=new ArrayList<>();for(ScanResult r:seen.values())if(r.isConnectable()&&visible(r)&&!isTarget(r.getDevice().getAddress()))items.add(r.getDevice().getAddress());Collections.sort(items);if(items.isEmpty()){new AlertDialog.Builder(this).setMessage("먼저 BLE 검색을 시작하세요. 연결 가능한 장치가 필요합니다.").setPositiveButton("확인",null).show();return;}String[] labels=new String[items.size()];boolean[] checks=new boolean[items.size()];Set<String> pending=new HashSet<>(autoAllowed);for(int i=0;i<items.size();i++){String a=items.get(i);labels[i]=displayName(a)+" / "+a;checks[i]=pending.contains(a);}new AlertDialog.Builder(this).setTitle("본인 소유 또는 조회 허가 장치만 선택").setMultiChoiceItems(labels,checks,(d,i,c)->{if(c)pending.add(items.get(i));else pending.remove(items.get(i));}).setNegativeButton("취소",null).setPositiveButton("적용",(d,w)->{cancelAuto();autoAllowed.clear();autoAllowed.addAll(pending);autoCheck.setChecked(true);autoNextAt=Math.max(scanAt+10000,SystemClock.elapsedRealtime());}).show();}
 boolean autoEligible(String a,long now){ScanResult r=seen.get(a);return autoAllowed.contains(a)&&!autoAttempted.contains(a)&&!isTarget(a)&&r!=null&&r.isConnectable()&&visible(r)&&now-last.getOrDefault(a,0L)<10000&&!gattStatus.getOrDefault(a,"").startsWith("GATT 조회 완료");}
 void autoTick(long now){if(autoStatus==null)return;if(!autoEnabled){autoStatus.setText("자동 조회 꺼짐");return;}if(!scanning||!active){autoStatus.setText("자동 조회 대기 · BLE 검색 필요");return;}if(retryTarget){autoStatus.setText("자동 조회 대기 · S펜 직접 연결 우선");return;}int pending=0;String next=null;for(String a:autoAllowed)if(autoEligible(a,now)){pending++;if(next==null||seen.get(a).getRssi()>seen.get(next).getRssi())next=a;}autoStatus.setText("자동 조회 · 허용 "+autoAllowed.size()+"개 / 완료 "+autoOk+" / 실패 "+autoFail+" / 대기 "+pending+"\n"+(autoInFlight?"조회 중: "+displayName(autoAddress):activeGatt!=null?"개별 조회 중":now<autoNextAt?"시작까지 "+((autoNextAt-now+999)/1000)+"초":pending==0?"새 조회 대상 대기":"순차 조회 준비"));if(!autoInFlight&&activeGatt==null&&next!=null&&now>=autoNextAt){autoAttempted.add(next);autoAddress=next;autoInFlight=true;beginQuery(next,10000);}}
 void beginQuery(String address,long timeout){try{reportGatt(address,"GATT 연결 중");BluetoothGatt g=adapter.getRemoteDevice(address).connectGatt(this,false,gattCallback,BluetoothDevice.TRANSPORT_LE);activeGatt=g;if(g==null){finishQuery(address,"GATT 연결 객체 없음",false);return;}h.postDelayed(()->{if(activeGatt==g)finishQuery(address,"GATT 조회 시간 초과",false);},timeout);}catch(Exception e){finishQuery(address,"GATT 오류: "+e.getMessage(),false);}}
 void finishQuery(String a,String msg,boolean ok){reportGatt(a,msg);if(autoInFlight){if(ok)autoOk++;else autoFail++;autoInFlight=false;autoAddress="";autoNextAt=SystemClock.elapsedRealtime()+1000;}closeGatt();}
 void querySelected(){if(!allowed()){request();return;}if(selected==null){status.setText("먼저 장치를 선택하세요");return;}
 ScanResult r=seen.get(selected);if(r==null||!r.isConnectable()){status.setText("연결 가능한 BLE 광고가 확인된 장치만 직접 조회할 수 있습니다");return;}
 final String address=selected;
 new AlertDialog.Builder(this).setTitle("장치 정보 조회").setMessage("선택한 장치에만 일시적으로 BLE 연결하여 공개된 이름·제조사·모델을 읽습니다. 페어링이나 설정 변경은 하지 않습니다. 본인 장치 또는 허가받은 장치만 조회하세요.").setNegativeButton("취소",null).setPositiveButton("조회",(d,w)->{
 cancelAuto();stopTarget();closeGatt();adapter.cancelDiscovery();beginQuery(address,15000);
 }).show();}
 void reportGatt(String a,String msg){status.setText(msg);gattStatus.put(a,msg);write("gatt_status",a,0,msg);if(a.equals(selected))select(a);lastListRefresh=0;if(radar!=null)radar.invalidate();}
 void closeGatt(){BluetoothGatt g=activeGatt;activeGatt=null;reads.clear();if(g!=null){try{g.disconnect();}catch(Exception ignored){}try{g.close();}catch(Exception ignored){}}}
 final BluetoothGattCallback gattCallback=new BluetoothGattCallback(){
 @Override public void onConnectionStateChange(BluetoothGatt g,int statusCode,int state){h.post(()->{if(g!=activeGatt)return;if(statusCode==BluetoothGatt.GATT_SUCCESS&&state==BluetoothProfile.STATE_CONNECTED){reportGatt(g.getDevice().getAddress(),"GATT 서비스 검색 중");if(!g.discoverServices()){finishQuery(g.getDevice().getAddress(),"서비스 검색 시작 실패",false);}}else{finishQuery(g.getDevice().getAddress(),statusCode==133?"GATT 연결 실패 (133)":"GATT 연결 종료 / 코드 "+statusCode,false);}});}
 @Override public void onServicesDiscovered(BluetoothGatt g,int code){h.post(()->{if(g!=activeGatt)return;if(code!=BluetoothGatt.GATT_SUCCESS){finishQuery(g.getDevice().getAddress(),"서비스 검색 실패: "+code,false);return;}String a=g.getDevice().getAddress();StringBuilder info=new StringBuilder();for(BluetoothGattService svc:g.getServices()){info.append(svc.getUuid());String decoded=asciiUuid(svc.getUuid());if(!decoded.isEmpty())info.append(" [문자열: ").append(decoded).append("]");info.append("\n");}
 details.put(a,"서비스: "+info);write("gatt_services",a,0,info.toString());
 for(int id:new int[]{0x2A00,0x2A29,0x2A24,0x2A27,0x2A01,0x2A19})for(BluetoothGattService svc:g.getServices()){BluetoothGattCharacteristic ch=svc.getCharacteristic(uuid(id));if(ch!=null&&(ch.getProperties()&BluetoothGattCharacteristic.PROPERTY_READ)!=0)reads.add(ch);}
 nextRead(g);});}
 @Override public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic ch,byte[] value,int code){byte[] copy=value.clone();h.post(()->{if(g!=activeGatt)return;String a=g.getDevice().getAddress();if(code==BluetoothGatt.GATT_SUCCESS){String v=(ch.getUuid().equals(uuid(0x2A01))||ch.getUuid().equals(uuid(0x2A19)))?hex(copy):new String(copy,java.nio.charset.StandardCharsets.UTF_8).trim();if(ch.getUuid().equals(uuid(0x2A00))&&!v.isEmpty()){resolved.put(a,v);gattNames.put(a,v);lastListRefresh=0;if(a.equals(selected))chosen.setText("선택: "+displayName(a));if(radar!=null)radar.invalidate();}if(ch.getUuid().equals(uuid(0x2A29))&&!v.isEmpty())gattManufacturers.put(a,v);details.put(a,details.getOrDefault(a,"")+"\n"+ch.getUuid()+": "+v);write("gatt_read",a,0,ch.getUuid()+":"+v);}else write("gatt_error",a,code,ch.getUuid().toString());nextRead(g);});}
 @Override public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic ch,int code){if(Build.VERSION.SDK_INT<33){byte[] v=ch.getValue();onCharacteristicRead(g,ch,v==null?new byte[0]:v,code);}}
 };
 void nextRead(BluetoothGatt g){while(!reads.isEmpty()){BluetoothGattCharacteristic c=reads.remove();try{if(g.readCharacteristic(c))return;}catch(Exception ignored){}}String a=g.getDevice().getAddress();finishQuery(a,"GATT 조회 완료 (공개 정보만)",true);}
 void feedback(int strength){long now=SystemClock.elapsedRealtime();if(now-lastBeep<Math.max(150,1300-strength*11))return;lastBeep=now;if(sound&&tone!=null)tone.startTone(ToneGenerator.TONE_PROP_BEEP,90);if(vibrate&&vibrator!=null&&vibrator.hasVibrator())vibrator.vibrate(VibrationEffect.createOneShot(70,VibrationEffect.DEFAULT_AMPLITUDE));}
 public void onSensorChanged(SensorEvent e){float x=e.values[0],y=e.values[1],z=e.values[2];field=(float)Math.sqrt(x*x+y*y+z*z);if(Float.isNaN(baseline))baseline=field;delta=field-baseline;long now=SystemClock.elapsedRealtime();if(now-lastMagLog>=200){lastMagLog=now;write("mag","",field,x+";"+y+";"+z+";"+delta);}}
 public void onAccuracyChanged(Sensor s,int a){}
 void write(String type,String id,float val,String extra){if(log==null)return;try{log.write(System.currentTimeMillis()+","+type+",\""+id.replace("\"","\"\"")+"\","+val+",\""+extra.replace("\"","\"\"").replace("\n"," ")+"\"\n");}catch(IOException ignored){}}
 void exportLog(){try{if(log!=null)log.flush();Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.setType("text/csv");i.putExtra(Intent.EXTRA_TITLE,"spenfind-"+System.currentTimeMillis()+".csv");startActivityForResult(i,2);}catch(Exception e){status.setText("저장 오류: "+e);}}
 @Override protected void onActivityResult(int r,int c,Intent data){super.onActivityResult(r,c,data);if(r==2&&c==RESULT_OK&&data!=null)try{if(log!=null)log.flush();try(InputStream in=new FileInputStream(new File(getFilesDir(),"measurements.csv"));OutputStream out=getContentResolver().openOutputStream(data.getData())){byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);}Toast.makeText(this,"CSV 저장 완료",Toast.LENGTH_SHORT).show();}catch(Exception e){status.setText("CSV 오류: "+e);}}
 @Override protected void onResume(){super.onResume();active=true;IntentFilter f=new IntentFilter();f.addAction(BluetoothDevice.ACTION_FOUND);f.addAction(BluetoothDevice.ACTION_NAME_CHANGED);f.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);if(Build.VERSION.SDK_INT>=33)registerReceiver(discoveryReceiver,f,Context.RECEIVER_EXPORTED);else registerReceiver(discoveryReceiver,f);receiverRegistered=true;if(mag!=null)sm.registerListener(this,mag,SensorManager.SENSOR_DELAY_GAME);h.post(tick);}
 @Override protected void onPause(){active=false;stopTarget();h.removeCallbacks(tick);sm.unregisterListener(this);stopScan();closeGatt();try{if(adapter!=null&&allowed())adapter.cancelDiscovery();}catch(Exception ignored){}if(receiverRegistered){unregisterReceiver(discoveryReceiver);receiverRegistered=false;}try{if(log!=null)log.flush();}catch(IOException ignored){}super.onPause();}
 @Override protected void onDestroy(){if(tone!=null)tone.release();try{if(log!=null)log.close();}catch(IOException ignored){}super.onDestroy();}
}
