package com.serafico.orchestrator;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.widget.*;
import android.view.*;
import android.graphics.Typeface;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

public class GradientStudioActivity extends AppCompatActivity {
    private int strokeColor=Color.parseColor("#536C6C"), gradientColor=Color.parseColor("#E76F51");
    private int angle=135, fade=70, fill=35, strokeWidth=1;
    private TextView preview;
    private LinearLayout root;
    private static final int EXPORT=71;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.rgb(14,14,16));
        getWindow().setNavigationBarColor(Color.rgb(14,14,16));
        root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(14,14,16)); root.setPadding(dp(20),dp(22),dp(20),dp(20));
        ScrollView scroll=new ScrollView(this); scroll.addView(root);
        setContentView(scroll);
        TextView heading=label("Gradient & Stroke Studio",22,true); root.addView(heading);
        TextView sub=label("Temporary visual tuning panel",13,false); sub.setPadding(0,dp(4),0,dp(18)); root.addView(sub);
        preview=label("Configured timeout\nPreview card",15,true); preview.setGravity(Gravity.CENTER);
        preview.setBackground(new PreviewDrawable()); LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(-1,dp(116)); pp.bottomMargin=dp(22); root.addView(preview,pp);
        section("STROKE");
        addSeek("Stroke thickness",0,8,strokeWidth," dp",v->{strokeWidth=v;updatePreview();});
        addColorField("Stroke color",strokeColor,true);
        section("GRADIENT");
        addSeek("Gradient angle",0,360,angle,"°",v->{angle=v;updatePreview();});
        addSeek("Fade level",0,100,fade,"%",v->{fade=v;updatePreview();});
        addColorField("Gradient color",gradientColor,false);
        addSeek("Shape coverage",0,100,fill,"%",v->{fill=v;updatePreview();});
        LinearLayout actions=new LinearLayout(this); actions.setGravity(Gravity.CENTER_VERTICAL); actions.setPadding(0,dp(20),0,0);
        Button reset=button("Reset"); reset.setOnClickListener(v->{strokeWidth=1;strokeColor=Color.parseColor("#536C6C");angle=135;fade=70;fill=35;gradientColor=Color.parseColor("#E76F51");restartStudioActivity();});
        Button export=button("Export specifications"); export.setOnClickListener(v->exportJson());
        actions.addView(reset,new LinearLayout.LayoutParams(0,dp(48),1));
        LinearLayout.LayoutParams ep=new LinearLayout.LayoutParams(0,dp(48),1);ep.setMarginStart(dp(10));actions.addView(export,ep);root.addView(actions);
    }
    private void restartStudioActivity(){ Intent i=getIntent();finish();startActivity(i); }
    private void section(String s){TextView t=label(s,12,true);t.setTextColor(0xFFA5B6B1);t.setPadding(0,dp(10),0,dp(8));root.addView(t);}
    private TextView label(String s,int size,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextColor(Color.WHITE);t.setTextSize(size);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;}
    private void addSeek(String name,int min,int max,int value,String unit,java.util.function.IntConsumer changed){
        TextView title=label(name+"  ·  "+value+unit,14,true);root.addView(title);
        SeekBar bar=new SeekBar(this);bar.setMax(max-min);bar.setProgress(value-min);root.addView(bar);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar b,int p,boolean u){int v=p+min;title.setText(name+"  ·  "+v+unit);changed.accept(v);}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});
        LinearLayout.LayoutParams p=(LinearLayout.LayoutParams)bar.getLayoutParams();p.bottomMargin=dp(12);bar.setLayoutParams(p);
    }
    private void addColorField(String name,int initial,boolean stroke){
        TextView title=label(name,14,true);root.addView(title);
        EditText input=new EditText(this);input.setSingleLine(true);input.setText(String.format("#%06X",(0xFFFFFF&initial)));input.setTextColor(Color.WHITE);input.setHintTextColor(0xFF888888);input.setBackgroundColor(0xFF202124);input.setPadding(dp(12),0,dp(12),0);root.addView(input,new LinearLayout.LayoutParams(-1,dp(46)));
        input.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){}public void onTextChanged(CharSequence s,int st,int before,int count){try{int color=Color.parseColor(s.toString());if(stroke)strokeColor=color;else gradientColor=color;updatePreview();}catch(Exception ignored){}}public void afterTextChanged(android.text.Editable e){}});
        View spacer=new View(this);root.addView(spacer,new LinearLayout.LayoutParams(1,dp(12)));
    }
    private Button button(String s){Button b=new Button(this);b.setText(s);b.setTextColor(Color.WHITE);b.setAllCaps(false);b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF273939));return b;}
    private void updatePreview(){if(preview!=null)preview.invalidate();}
    private void exportJson(){
        try{
            JSONObject spec=new JSONObject();JSONObject stroke=new JSONObject();stroke.put("width_dp",strokeWidth);stroke.put("color",String.format("#%06X",0xFFFFFF&strokeColor));
            JSONObject grad=new JSONObject();grad.put("angle_degrees",angle);grad.put("fade_percent",fade);grad.put("color",String.format("#%06X",0xFFFFFF&gradientColor));grad.put("fill_percent",fill);
            spec.put("stroke",stroke);spec.put("gradient",grad);spec.put("schema","serafico-gradient-studio-v1");
            Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/json");i.putExtra(Intent.EXTRA_TITLE,"serafico-gradient-spec.json");startActivityForResult(i,EXPORT);pendingJson=spec.toString(2);
        }catch(Exception e){Toast.makeText(this,"Could not prepare JSON",Toast.LENGTH_SHORT).show();}
    }
    private String pendingJson;
    @Override protected void onActivityResult(int req,int result,Intent data){super.onActivityResult(req,result,data);if(req==EXPORT&&result==Activity.RESULT_OK&&data!=null){try(OutputStream out=getContentResolver().openOutputStream(data.getData())){out.write(pendingJson.getBytes(StandardCharsets.UTF_8));Toast.makeText(this,"Specifications exported",Toast.LENGTH_SHORT).show();}catch(Exception e){Toast.makeText(this,"Export failed",Toast.LENGTH_SHORT).show();}}}
    private int dp(int x){return (int)(x*getResources().getDisplayMetrics().density+.5f);}
    private class PreviewDrawable extends Drawable{
        Paint p=new Paint(3);RectF r=new RectF();
        public void draw(Canvas c){android.graphics.Rect b=getBounds();r.set(b.left,b.top,b.right,b.bottom);float rad=dp(18);p.setStyle(Paint.Style.FILL);p.setShader(null);p.setColor(0xFF1E2121);c.drawRoundRect(r,rad,rad,p);
            if(fill>0){double a=Math.toRadians(angle);float dx=(float)Math.cos(a),dy=(float)Math.sin(a);float length=(float)Math.hypot(r.width(),r.height())*fill/100f;float cx=r.left,cy=r.top;int alpha=Math.round(255f*fade/100f);int color=(gradientColor&0x00FFFFFF)|(alpha<<24);p.setShader(new LinearGradient(cx,cy,cx+dx*length,cy+dy*length,color,0x00000000,Shader.TileMode.CLAMP));c.save();Path clip=new Path();clip.addRoundRect(r,rad,rad,Path.Direction.CW);c.clipPath(clip);c.drawRoundRect(r,rad,rad,p);c.restore();p.setShader(null);}
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(strokeWidth));p.setColor(strokeColor);c.drawRoundRect(r,rad,rad,p);p.setStyle(Paint.Style.FILL);
        }
        public void setAlpha(int a){} public void setColorFilter(android.graphics.ColorFilter f){} public int getOpacity(){return -3;}
    }
}