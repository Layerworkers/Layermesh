package de.farmmanager.app;
import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.*;
import com.journeyapps.barcodescanner.*;
import com.google.zxing.*;
import java.util.*;
public final class ScannerActivity extends Activity {
 private DecoratedBarcodeView scanner;
 private boolean running,finished,torch;
 private Button torchButton;
 @Override public void onCreate(Bundle b){
  super.onCreate(b);
  LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(0xff11191d);
  LinearLayout bar=new LinearLayout(this);bar.setGravity(Gravity.CENTER_VERTICAL);
  Button close=new Button(this);close.setText("Zurück");close.setOnClickListener(v->finish());bar.addView(close);
  TextView title=new TextView(this);title.setText("QR / Barcode");title.setTextColor(Color.WHITE);title.setTextSize(18);bar.addView(title,new LinearLayout.LayoutParams(0,-2,1));
  torchButton=new Button(this);torchButton.setText("Licht an");torchButton.setOnClickListener(v->{if(!running)return;torch=!torch;if(torch)scanner.setTorchOn();else scanner.setTorchOff();torchButton.setText(torch?"Licht aus":"Licht an");});bar.addView(torchButton);root.addView(bar);
  scanner=new DecoratedBarcodeView(this);scanner.setStatusText("Etikett mittig in den Rahmen halten");
  scanner.getBarcodeView().setDecoderFactory(new DefaultDecoderFactory(Arrays.asList(BarcodeFormat.QR_CODE,BarcodeFormat.CODE_128,BarcodeFormat.CODE_39,BarcodeFormat.EAN_13,BarcodeFormat.EAN_8,BarcodeFormat.UPC_A,BarcodeFormat.DATA_MATRIX,BarcodeFormat.ITF)));
  scanner.decodeContinuous(new BarcodeCallback(){
   @Override public void barcodeResult(BarcodeResult r){if(finished||r==null||r.getText()==null||r.getText().isEmpty())return;finished=true;setResult(RESULT_OK,new Intent().putExtra("code",r.getText()));finish();}
   @Override public void possibleResultPoints(List<ResultPoint> points){}
  });
  root.addView(scanner,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
  if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.CAMERA},7);
 }
 private void resumeCamera(){if(finished||running||checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)return;try{scanner.resume();running=true;}catch(Exception e){fail("Handykamera nicht verfügbar.");}}
 private void fail(String msg){if(finished)return;finished=true;setResult(RESULT_CANCELED,new Intent().putExtra("error",msg));finish();}
 @Override protected void onResume(){super.onResume();resumeCamera();}
 @Override protected void onPause(){if(running){scanner.pause();running=false;torch=false;torchButton.setText("Licht an");}super.onPause();}
 @Override public void onRequestPermissionsResult(int code,String[] p,int[] grants){super.onRequestPermissionsResult(code,p,grants);if(code==7){if(grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED)resumeCamera();else fail("Kameraberechtigung fehlt. In Android-Einstellungen für FarmManager erlauben.");}}
}