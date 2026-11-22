package com.serafico.orchestrator;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.Region;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Spinner;
import androidx.core.content.ContextCompat;

/** Native reconstruction of the reference's nine-channel spring solver and elastic Bézier geometry. */
final class ElasticFormatPopup extends FrameLayout implements Choreographer.FrameCallback {
    interface Listener { void onSelected(int position); }

    private static final class Spring {
        double stiffness, damping, mass, value, target, velocity;
        Spring(double k, double d, double m, double v) { stiffness=k; damping=d; mass=m; value=target=v; }
        void config(double k,double d,double m){stiffness=k;damping=d;mass=m;}
        void step(double dt) {
            double remaining=Math.min(dt,0.05);
            while(remaining>0){double s=Math.min(remaining,0.008);double force=-stiffness*(value-target);double dampingForce=-damping*velocity;double acceleration=(force+dampingForce)/mass;velocity+=acceleration*s;value+=velocity*s;remaining-=s;}
        }
        boolean settled(double t){return Math.abs(value-target)<t&&Math.abs(velocity)<t;}
    }
    private static final class Rect { double cx,cy,w,h,r; Rect(double x,double y,double w,double h,double r){cx=x;cy=y;this.w=w;this.h=h;this.r=r;} }

    private final Activity activity;
    private final Spinner spinner;
    private final Listener listener;
    private final Paint surfacePaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadePaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape=new Path();
    private final RectF bounds=new RectF();
    private final LinearLayout options;
    private final Spring sx=new Spring(335,23.5,1.0,0), sy=new Spring(315,22.5,1.0,0), sw=new Spring(365,20.0,0.94,180), sh=new Spring(295,17.5,1.06,48), sr=new Spring(325,22.5,1.0,24), sp=new Spring(335,25.5,1.0,0), hover=new Spring(450,28,0.8,1), side=new Spring(260,14.5,0.9,0), cap=new Spring(280,15.5,0.9,0);
    private Rect closed=new Rect(0,0,180,48,24), open=new Rect(0,0,296,274,22);
    private boolean opening=true, scheduled, done, interactive, touchSequenceInside;
    private long lastFrame;
    private float density;

    static void show(Activity activity, Spinner spinner, Listener listener) {
        ViewGroup host=activity.findViewById(android.R.id.content);
        if(host==null)return;
        ElasticFormatPopup popup=new ElasticFormatPopup(activity,spinner,listener);
        host.addView(popup,new ViewGroup.LayoutParams(-1,-1));
        popup.post(() -> { if (!popup.done) { popup.measureGeometry(true); popup.start(); } });
    }

    private ElasticFormatPopup(Activity a,Spinner s,Listener l){
        super(a);activity=a;spinner=s;listener=l;density=getResources().getDisplayMetrics().density;
        setWillNotDraw(false);setClickable(true);setFocusable(true);
        options=new LinearLayout(a);options.setOrientation(LinearLayout.VERTICAL);options.setPadding(0,dp(6),0,dp(6));
        android.widget.SpinnerAdapter adapter=s.getAdapter();
        for(int i=0;i<adapter.getCount();i++){
            final int index=i;
            View row=adapter.getDropDownView(i,null,options);
            row.setEnabled(false);
            row.setOnClickListener(v->{if(done||!interactive)return;setInteractive(false);listener.onSelected(index);closeAfterSelection();});
            options.addView(row,new LinearLayout.LayoutParams(-1,ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        addView(options,new FrameLayout.LayoutParams(dp(296),ViewGroup.LayoutParams.WRAP_CONTENT,Gravity.TOP|Gravity.LEFT));
        options.setOnClickListener(v->{});
        setLayerType(View.LAYER_TYPE_HARDWARE,null);
    }

    private int dp(double v){return (int)Math.round(v*density);}
    private void measureGeometry(boolean snap){
        int[] loc=new int[2];spinner.getLocationOnScreen(loc);int[] hostLoc=new int[2];((View)getParent()).getLocationOnScreen(hostLoc);
        double bx=(loc[0]-hostLoc[0])/density,by=(loc[1]-hostLoc[1])/density,bw=spinner.getWidth()/density,bh=spinner.getHeight()/density;
        closed=new Rect(bx+bw/2.0,by+bh/2.0,Math.max(120,bw),Math.max(40,bh),bh/2.0);
        int width=dp(Math.min(296,getWidth()/density-40));
        options.measure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
        int natural=options.getMeasuredHeight();
        open=new Rect(getWidth()/density/2.0,getHeight()/density/2.0,width/density,natural/density,22);
        FrameLayout.LayoutParams optionsParams=new FrameLayout.LayoutParams(width,natural,Gravity.TOP|Gravity.LEFT);
        options.setLayoutParams(optionsParams);
        options.setX(dp(open.cx-open.w/2));
        options.setY(dp(open.cy-open.h/2));
        Rect target=opening?closed:open;
        if(snap){sx.value=target.cx;sy.value=target.cy;sw.value=target.w;sh.value=target.h;sr.value=target.r;side.value=0;cap.value=0;}
        sx.target=target.cx;sy.target=target.cy;sw.target=target.w;sh.target=target.h;sr.target=target.r;
    }

    private void start(){opening=true;measureGeometry(true);configureOpen();sw.velocity+=240;sh.velocity+=320;side.target=0;cap.target=0;side.velocity+=195;cap.velocity+=130;sx.target=open.cx;sy.target=open.cy;sw.target=open.w;sh.target=open.h;sr.target=open.r;sp.target=1;schedule();}
    private void configureOpen(){sx.config(330,23.5,1);sy.config(315,22.5,1);sw.config(365,19.5,.92);sh.config(295,17.5,1.06);sr.config(330,22,1);sp.config(330,25,1);side.config(250,14,.92);cap.config(270,15,.92);}
    private void configureClose(){sx.config(370,26.5,.96);sy.config(360,26,.98);sw.config(395,25,.94);sh.config(350,23,1.02);sr.config(360,25,.98);sp.config(390,28,.95);side.config(310,18,.9);cap.config(320,19,.9);}
    private void closeAfterSelection(){setInteractive(false);sw.velocity-=120;sh.velocity-=120;side.velocity-=95;postDelayed(this::close,85);}
    private void close(){if(done||!opening)return;setInteractive(false);opening=false;configureClose();sw.velocity+=90;sh.velocity+=110;side.target=0;cap.target=0;side.velocity-=120;cap.velocity-=80;sx.target=closed.cx;sy.target=closed.cy;sw.target=closed.w;sh.target=closed.h;sr.target=closed.r;sp.target=0;hover.target=1;schedule();}
    private void schedule(){if(!scheduled){scheduled=true;lastFrame=0;Choreographer.getInstance().postFrameCallback(this);}}
    @Override public void doFrame(long frameTimeNanos){if(done)return;if(lastFrame==0)lastFrame=frameTimeNanos;double dt=(frameTimeNanos-lastFrame)/1_000_000_000.0;lastFrame=frameTimeNanos;
        sx.step(dt);sy.step(dt);sw.step(dt);sh.step(dt);sr.step(dt);sp.step(dt);hover.step(dt);side.step(dt);cap.step(dt);render();
        double p=Math.max(0,Math.min(1.15,sp.value));
        double modalAlpha=Math.max(0,Math.min(1,(p-.32)/.68));
        boolean geometryNearTarget=Math.abs(sx.value-(opening?open.cx:closed.cx))<1.0
                &&Math.abs(sy.value-(opening?open.cy:closed.cy))<1.0
                &&Math.abs(sw.value-(opening?open.w:closed.w))<1.0
                &&Math.abs(sh.value-(opening?open.h:closed.h))<1.0
                &&Math.abs(sr.value-(opening?open.r:closed.r))<1.0;
        boolean nearlySettled=sx.settled(.8)&&sy.settled(.8)&&sw.settled(.8)&&sh.settled(.8)
                &&sr.settled(.8)&&sp.settled(.008)&&hover.settled(.01)&&side.settled(.15)&&cap.settled(.15);
        // Liberar um pouco antes do repouso absoluto: a forma já está visualmente no destino.
        boolean readyToInteract=opening&&modalAlpha>=.97&&geometryNearTarget;
        boolean readyToRemove=!opening&&p<=.018&&geometryNearTarget;
        if(readyToInteract)setInteractive(true);
        if(!nearlySettled&&!readyToRemove){Choreographer.getInstance().postFrameCallback(this);}
        else{Rect t=opening?open:closed;sx.value=t.cx;sy.value=t.cy;sw.value=t.w;sh.value=t.h;sr.value=t.r;sp.value=opening?1:0;side.value=0;cap.value=0;render();scheduled=false;lastFrame=0;if(opening)setInteractive(true);else removeSelf();}}

    private void render(){double w=Math.max(40,sw.value),h=Math.max(32,sh.value),r=Math.max(12,sr.value),p=Math.max(0,Math.min(1.15,sp.value));double targetW=opening?open.w:closed.w,targetH=opening?open.h:closed.h;double ow=w-targetW,oh=h-targetH;
        double rawSide=side.value+sw.velocity*.0085+ow*.24-oh*.06;double rawCap=cap.value+sh.velocity*.0065+oh*.16;double maxSide=Math.min(20,w*.085),maxCap=Math.min(14,h*.065);double sb=Math.max(-maxSide*.75,Math.min(maxSide,rawSide)),cb=Math.max(-maxCap*.75,Math.min(maxCap,rawCap));
        double px=Math.max(0,Math.ceil(Math.max(0,sb)+2)),py=Math.max(0,Math.ceil(Math.max(0,cb)+2));double bw=w+px*2,bh=h+py*2;
        buildPath(px,py,w,h,r,sb,cb);double left=sx.value-bw/2,top=sy.value-bh/2;
        bounds.set((float)left,(float)top,(float)(left+bw),(float)(top+bh));
        double contentW=open.w,contentH=open.h;
        float modalAlpha=(float)Math.max(0,Math.min(1,(p-.32)/.68));
        options.setAlpha(modalAlpha);options.setScaleX((float)(.86+.14*p));options.setScaleY((float)(.86+.14*p));
        surfacePaint.setAlpha(255);
        options.setX(dp(sx.value-contentW/2));options.setY(dp(sy.value-contentH/2));
        for(int i=0;i<options.getChildCount();i++){View row=options.getChildAt(i);row.setTranslationY((float)Math.max(0,(1-Math.max(0,Math.min(1,p)))*(5+i*2.2)*density));}
        invalidate();
    }

    private void buildPath(double x,double y,double w,double h,double radius,double sideBow,double capBow){shape.reset();double r=Math.max(2,Math.min(radius,Math.min(w*.49,h*.49))),k=.55228475,c=r*k;double x0=x,y0=y,x1=x+w,y1=y+h;double topSpan=Math.max(0,w-2*r),sideSpan=Math.max(0,h-2*r),topCtrl=topSpan*.28,topApex=y0-capBow,botApex=y1+capBow,sideCtrl=sideSpan*.28,rightApex=x1+sideBow,leftApex=x0-sideBow;double sideSlope=sideSpan>1?(sideBow/(sideSpan*.5))*(r*.35):0,capSlope=topSpan>1?(capBow/(topSpan*.5))*(r*.35):0;
        shape.moveTo((float)(x0+r),(float)y0);
        shape.cubicTo((float)(x0+r+topCtrl),(float)topApex,(float)(x1-r-topCtrl),(float)topApex,(float)(x1-r),(float)y0);
        shape.cubicTo((float)(x1-r+c+capSlope),(float)y0,(float)(x1+sideSlope),(float)(y0+r-c),(float)x1,(float)(y0+r));
        shape.cubicTo((float)rightApex,(float)(y0+r+sideCtrl),(float)rightApex,(float)(y1-r-sideCtrl),(float)x1,(float)(y1-r));
        shape.cubicTo((float)(x1+sideSlope),(float)(y1-r+c),(float)(x1-r+c+capSlope),(float)y1,(float)(x1-r),(float)y1);
        shape.cubicTo((float)(x1-r-topCtrl),(float)botApex,(float)(x0+r+topCtrl),(float)botApex,(float)(x0+r),(float)y1);
        shape.cubicTo((float)(x0+r-c-capSlope),(float)y1,(float)(x0-sideSlope),(float)(y1-r+c),(float)x0,(float)(y1-r));
        shape.cubicTo((float)leftApex,(float)(y1-r-sideCtrl),(float)leftApex,(float)(y0+r+sideCtrl),(float)x0,(float)(y0+r));
        shape.cubicTo((float)(x0-sideSlope),(float)(y0+r-c),(float)(x0+r-c-capSlope),(float)y0,(float)(x0+r),(float)y0);shape.close();
    }
    @Override protected void onDraw(Canvas c){super.onDraw(c);c.save();c.scale(density,density);c.translate(bounds.left,bounds.top);
        surfacePaint.setColor(ContextCompat.getColor(activity,R.color.bg_card));surfacePaint.setStyle(Paint.Style.FILL);c.drawPath(shape,surfacePaint);
        surfacePaint.setStyle(Paint.Style.STROKE);surfacePaint.setStrokeWidth(1);surfacePaint.setColor(ContextCompat.getColor(activity,R.color.stroke_subtle));c.drawPath(shape,surfacePaint);c.restore();}
    @Override protected void dispatchDraw(Canvas c){
        Path clip=new Path(shape);Matrix matrix=new Matrix();matrix.setScale(density,density);
        clip.transform(matrix);clip.offset(bounds.left*density,bounds.top*density);
        c.save();c.clipPath(clip);

        // O HTML mantém o rosto do botão dentro da mesma superfície morfável.
        // Aqui desenhamos o próprio Spinner nessa camada, acima da superfície,
        // enquanto o conteúdo do modal faz o crossfade inverso.
        double p=Math.max(0,Math.min(1.15,sp.value));
        int buttonAlpha=(int)Math.round(255*Math.max(0,Math.min(1,1-p*2.4)));
        if(buttonAlpha>0 && spinner.getWidth()>0 && spinner.getHeight()>0){
            int[] spinnerLoc=new int[2],hostLoc=new int[2];
            spinner.getLocationOnScreen(spinnerLoc);
            ((View)getParent()).getLocationOnScreen(hostLoc);
            float x=spinnerLoc[0]-hostLoc[0],y=spinnerLoc[1]-hostLoc[1];
            float scale=(float)(1-p*.14);
            int layer=c.saveLayerAlpha(0,0,getWidth(),getHeight(),buttonAlpha);
            c.translate(x+spinner.getWidth()/2f,y+spinner.getHeight()/2f);
            c.scale(scale,scale);
            c.translate(-spinner.getWidth()/2f,-spinner.getHeight()/2f);
            spinner.draw(c);
            c.restoreToCount(layer);
        }
        super.dispatchDraw(c);c.restore();
    }
    private void setInteractive(boolean enabled){
        interactive=enabled&&!done&&opening;
        for(int i=0;i<options.getChildCount();i++)options.getChildAt(i).setEnabled(interactive);
    }
    private boolean isInsideAnimatedShape(float xPx,float yPx){
        Path clip=new Path(shape);Matrix matrix=new Matrix();matrix.setScale(density,density);
        clip.transform(matrix);clip.offset(bounds.left*density,bounds.top*density);
        Region clipRegion=new Region(0,0,getWidth(),getHeight());
        Region shapeRegion=new Region();shapeRegion.setPath(clip,clipRegion);
        return shapeRegion.contains(Math.round(xPx),Math.round(yPx));
    }
    @Override public boolean dispatchTouchEvent(MotionEvent e){
        if(done)return true;
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            touchSequenceInside=isInsideAnimatedShape(e.getX(),e.getY());
            if(!touchSequenceInside){if(interactive)close();return true;}
            if(!interactive)return true;
            return super.dispatchTouchEvent(e);
        }
        if(!touchSequenceInside)return true;
        if(!interactive)return true;
        boolean handled=super.dispatchTouchEvent(e);
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)touchSequenceInside=false;
        return handled;
    }
    @Override public boolean onTouchEvent(MotionEvent e){return true;}
    private void removeSelf(){
        done=true;Choreographer.getInstance().removeFrameCallback(this);
        ViewGroup p=(ViewGroup)getParent();if(p!=null)p.removeView(this);
    }
}