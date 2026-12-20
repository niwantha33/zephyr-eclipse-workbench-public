// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.ui;

import io.github.niwantha33.zew.core.AiDataset;
import io.github.niwantha33.zew.core.AiDatasetTrainer;
import io.github.niwantha33.zew.core.AiIntegerModel;
import io.github.niwantha33.zew.core.AiSensorCapture;
import io.github.niwantha33.zew.core.AiSignalPipeline;
import io.github.niwantha33.zew.core.AiInferenceMonitor;
import io.github.niwantha33.zew.core.AiDspFeatures;
import io.github.niwantha33.zew.core.AiTrainableNetwork;
import io.github.niwantha33.zew.core.AiTargetTelemetry;
import org.eclipse.swt.graphics.GC;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.CancellationException;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.dialogs.InputDialog;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.ScrolledComposite;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.*;
import org.eclipse.ui.part.ViewPart;

/** Native dataset workspace. Long-running capture and training run in cancellable jobs. */
public final class AiDatasetStudioView extends ViewPart {
    public static final String ID = Activator.ID + ".aiDatasetStudio";
    private AiDataset data;
    private AiDatasetTrainer.Result trained;
    private Job active;
    private Composite body;
    private Label summary, status;
    private Table preview;
    private Text report;
    private Spinner epochs, gain, offset, window, feature, threshold;
    private Combo polarity,trainingMode;
    private Spinner hiddenUnits;
    private Button waveform, dspHeader, targetStart;
    private Label targetStatus;
    private Canvas targetChart, spectrumChart;
    private AiDspFeatures.Imported dspImport;
    private AiTargetTelemetry targetMonitor;
    private boolean targetComplete;
    private Canvas signalChart, topology, trainingChart, liveChart, classChart;
    private Label liveStatus, liveIdentity;
    private boolean liveComplete;
    private Button monitorStart, generateApp;
    private AiSignalPipeline.Config trainedPipeline;
    private String trainedRawSha;
    private AiInferenceMonitor liveMonitor;
    private int[] signalRaw=new int[0], signalProcessed=new int[0];
    private Button open, merge, save, train, export, replay, capture, cancel;

    @Override public void createPartControl(Composite parent) {
        parent.setLayout(new GridLayout(1,false));
        ScrolledComposite scroll = new ScrolledComposite(parent,SWT.V_SCROLL|SWT.H_SCROLL);
        scroll.setLayoutData(new GridData(SWT.FILL,SWT.FILL,true,true));
        scroll.setExpandHorizontal(true);
        scroll.setExpandVertical(true);
        body = new Composite(scroll,SWT.NONE);
        body.setLayout(new GridLayout(1,false));
        scroll.setContent(body);
        Label title = label(body,"ZEPHYR  /  DATASETS & TRAINING");
        title.setFont(JFaceResources.getHeaderFont());
        label(body,"Local numeric sensor datasets • Session-separated validation • Original integer CPU model");
        Group dataset = group("01  /  DATASET");
        Composite actions = row(dataset,4);
        open = button(actions,"Open CSV…", () -> openDataset(false));
        merge = button(actions,"Merge CSV…", () -> openDataset(true));
        save = button(actions,"Save CSV…", this::saveDataset);
        capture = button(actions,"Capture live…", this::capture);
        summary = label(dataset,"No dataset loaded.");
        preview = new Table(dataset,SWT.BORDER|SWT.FULL_SELECTION|SWT.V_SCROLL|SWT.H_SCROLL);
        preview.setHeaderVisible(true);
        preview.setLinesVisible(true);
        GridData td = new GridData(SWT.FILL,SWT.FILL,true,false);
        td.heightHint=180;
        preview.setLayoutData(td);
        Group signal = group("02  /  SIGNAL PREPROCESSING");
        label(signal,"Normalized features: gain → offset → clamp → trailing moving average. Reset at each session.");
        Composite dsp=row(signal,2);
        waveform=button(dsp,"Import waveform CSV → FFT/RMS…",this::importWaveform);
        dspHeader=button(dsp,"Export DSP C header…",this::exportDsp);
        label(signal,"Waveform input: 32 signed samples/window; features = RMS and three spectral-energy bands.");
        spectrumChart=canvas(signal,130);
        spectrumChart.addPaintListener(e->drawSpectrum(e.gc));
        Composite filters=row(signal,8);
        gain=spinner(filters,"Gain %",0,400,100);
        offset=spinner(filters,"Offset",-127,127,0);
        window=spinner(filters,"Window",1,16,1);
        feature=spinner(filters,"Feature",0,15,0);
        signalChart=canvas(signal,150);
        signalChart.addPaintListener(e->plot(e.gc,signalChart,signalRaw,signalProcessed,127,
                "Raw / processed · first session · sample index"));
        for(Spinner setting:new Spinner[]{gain,offset,window,feature})
            setting.addListener(SWT.Selection,e->settingsChanged());
        Group training = group("03  /  NETWORK DESIGN & TRAIN + QUANTIZE");
        label(training,"Train a floating-point readout on fixed ReLU features, then quantize with a shared scale.");
        Composite mode=row(training,4);
        new Label(mode,SWT.NONE).setText("Training mode");
        trainingMode=new Combo(mode,SWT.READ_ONLY);
        trainingMode.setItems(new String[]{"Fixed ReLU readout","Train both dense layers (QAT)"});
        trainingMode.select(0);
        hiddenUnits=spinner(mode,"Trainable hidden units",1,32,8);
        trainingMode.addListener(SWT.Selection,e->{
            epochs.setMaximum(trainingMode.getSelectionIndex()==1?100:40);
            settingsChanged();
        });
        hiddenUnits.addListener(SWT.Selection,e->settingsChanged());
        Composite design=row(training,4);
        threshold=spinner(design,"Hidden threshold",0,127,64);
        new Label(design,SWT.NONE).setText("ReLU polarity");
        polarity=new Combo(design,SWT.READ_ONLY);
        polarity.setItems(new String[]{"Both","Rising","Falling"});
        polarity.select(0);
        threshold.addListener(SWT.Selection,e->settingsChanged());
        polarity.addListener(SWT.Selection,e->settingsChanged());
        topology=canvas(training,100);
        topology.addPaintListener(e->drawTopology(e.gc));
        Composite settings = row(training,4);
        new Label(settings,SWT.NONE).setText("Epochs");
        epochs = new Spinner(settings,SWT.BORDER);
        epochs.setMinimum(1); epochs.setMaximum(40); epochs.setSelection(20);
        epochs.addListener(SWT.Selection,e->settingsChanged());
        train = button(settings,"Train + validate",this::train);
        cancel = button(settings,"Cancel job",() -> { if (active != null) active.cancel(); });
        trainingChart=canvas(training,165);
        trainingChart.addPaintListener(e->drawTraining(e.gc));
        Group results = group("04  /  VALIDATION & REPLAY");
        Composite outputs = row(results,3);
        export = button(outputs,"Export trained model…",this::export);
        replay = button(outputs,"Replay with model…",this::replay);
        generateApp=button(outputs,"Generate trained app…",this::generateApp);
        report = new Text(results,SWT.BORDER|SWT.MULTI|SWT.READ_ONLY|SWT.V_SCROLL|SWT.H_SCROLL);
        GridData rd=new GridData(SWT.FILL,SWT.FILL,true,false);
        rd.heightHint=220;
        report.setLayoutData(rd);
        Group live=group("05  /  LIVE HOST INFERENCE");
        label(live,"Select a model and start the existing loopback sensor bridge. Uses current preprocessing settings.");
        monitorStart=button(live,"Start live monitoring…",this::startMonitor);
        liveIdentity=label(live,"No model selected for live monitoring.");
        liveStatus=label(live,"No live session.");
        liveChart=canvas(live,145);
        liveChart.addPaintListener(e->drawLive(e.gc));
        classChart=canvas(live,130);
        classChart.addPaintListener(e->drawClasses(e.gc));
        Group target=group("06  /  TARGET INFERENCE TELEMETRY");
        button(target,"Open linked memory profiler…",()->{
            try{getSite().getPage().showView("io.github.niwantha33.zew.ui.memoryProfiler");}
            catch(org.eclipse.ui.PartInitException error){failure(error);}
        });
        label(target,"Receives model-bound target scores and hardware-cycle observations over the console bridge.");
        targetStart=button(target,"Start target monitoring…",this::startTarget);
        targetStatus=label(target,"No target session.");
        targetChart=canvas(target,165);
        targetChart.addPaintListener(e->drawTarget(e.gc));
        status=label(body,"Ready. No automatic downloads, target operations or data uploads.");
        scroll.addListener(SWT.Resize,e -> scroll.setMinSize(body.computeSize(
                Math.max(540,scroll.getClientArea().width),SWT.DEFAULT)));
        scroll.setMinSize(body.computeSize(640,SWT.DEFAULT));
        controls();
    }

    private static Label label(Composite parent,String text) {
        Label l=new Label(parent,SWT.WRAP);
        l.setText(text);
        l.setLayoutData(new GridData(SWT.FILL,SWT.CENTER,true,false));
        return l;
    }
    private Group group(String name) {
        Group g=new Group(body,SWT.NONE);
        g.setText(name);
        g.setLayout(new GridLayout(1,false));
        g.setLayoutData(new GridData(SWT.FILL,SWT.CENTER,true,false));
        return g;
    }
    private static Composite row(Composite parent,int n) {
        Composite c=new Composite(parent,SWT.NONE);
        c.setLayout(new GridLayout(n,false));
        c.setLayoutData(new GridData(SWT.FILL,SWT.CENTER,true,false));
        return c;
    }
    private static Button button(Composite parent,String title,Runnable action) {
        Button b=new Button(parent,SWT.PUSH);
        b.setText(title); b.addListener(SWT.Selection,e -> action.run()); return b;
    }
    private void controls() {
        boolean idle=active==null;
        open.setEnabled(idle); merge.setEnabled(idle&&data!=null);
        save.setEnabled(idle&&data!=null); capture.setEnabled(idle);
        train.setEnabled(idle&&data!=null); replay.setEnabled(idle&&data!=null);
        export.setEnabled(idle&&trained!=null); generateApp.setEnabled(idle&&trained!=null); cancel.setEnabled(!idle);
        epochs.setEnabled(idle);
        for(Spinner setting:new Spinner[]{gain,offset,window,feature,threshold})setting.setEnabled(idle);
        boolean full=trainingMode.getSelectionIndex()==1;
        polarity.setEnabled(idle&&!full);threshold.setEnabled(idle&&!full);
        trainingMode.setEnabled(idle);hiddenUnits.setEnabled(idle&&full);
        monitorStart.setEnabled(idle);waveform.setEnabled(idle);dspHeader.setEnabled(idle);targetStart.setEnabled(idle);
    }
    private void refresh(AiDataset next) {
        data=next; trained=null; dspImport=null; spectrumChart.redraw(); report.setText("");
        feature.setMaximum(data.inputs()-1); feature.setSelection(Math.min(feature.getSelection(),data.inputs()-1));
        settingsChanged();
        preview.removeAll();
        for (TableColumn c:preview.getColumns()) c.dispose();
        String[] names={"Session","Split","Time (us)","Label","Features"};
        int[] widths={120,100,140,100,260};
        for(int i=0;i<names.length;i++) {
            TableColumn c=new TableColumn(preview,SWT.LEFT);
            c.setText(names[i]); c.setWidth(widths[i]);
        }
        for(var sample:data.rows().stream().limit(200).toList()) {
            new TableItem(preview,SWT.NONE).setText(new String[]{sample.session(),sample.split(),
                Long.toString(sample.timeUs()),sample.label(),AiDataset.csv(sample.features())});
        }
        long trainCount=data.rows().stream().filter(r->r.split().equals("train")).count();
        summary.setText(data.rows().size()+" rows | "+data.inputs()+" features | "+data.labels()
                +" | Train "+trainCount+" / Validation "+(data.rows().size()-trainCount)
                +" | Preview first 200 rows");
        controls(); body.layout(true,true);
    }
    private Path choose(String title,String extension,boolean write) {
        FileDialog d=new FileDialog(getSite().getShell(),write?SWT.SAVE:SWT.OPEN);
        d.setText(title); d.setFilterExtensions(new String[]{"*."+extension});
        if(write) { d.setOverwrite(false); d.setFileName("zew-ai."+extension); }
        String s=d.open();
        if(s==null)return null;
        Path p=Path.of(s);
        if(!p.getFileName().toString().endsWith("."+extension))
            throw new IllegalArgumentException("Select a ."+extension+" file.");
        return p;
    }
    private void openDataset(boolean append) {
        try {
            Path p=choose("Open labelled feature dataset","csv",false);
            if(p==null)return;
            AiDataset next=AiDataset.load(p);
            refresh(append?data.merge(next):next);
            status.setText("Dataset loaded. Rights and physical sensor calibration are not verified.");
        }catch(Exception e){failure(e);}
    }
    private void saveDataset() {
        try {
            Path p=choose("Save new dataset snapshot","csv",true);
            if(p!=null){data.save(p);status.setText("Dataset snapshot saved.");}
        }catch(Exception e){failure(e);}
    }
    private void train() {
        AiDataset snapshot=data;
        var pipeline=configFor(snapshot.inputs());
        var design=design();
        boolean full=trainingMode.getSelectionIndex()==1;
        int units=hiddenUnits.getSelection();
        int count=epochs.getSelection();
        trained=null;report.setText("");trainingChart.redraw();
        work("Train and quantize", monitor -> {
            var processed=AiSignalPipeline.apply(snapshot,pipeline);
            var result=full?AiTrainableNetwork.train(processed,units,count,monitor::isCanceled)
                    :AiDatasetTrainer.train(processed,count,design,monitor::isCanceled);
            return ()->{trained=result;trainedPipeline=pipeline;trainedRawSha=snapshot.sha256();
                report.setText(trainingEvidence());trainingChart.redraw();
                status.setText("Training and quantized validation complete; host evidence only.");};
        });
    }
    private void export() {
        try {
            Path p=choose("Export new trained model","zewai",true);
            if(p==null)return;
            Path evidence=p.resolveSibling(p.getFileName()+".training.txt");
            Path header=p.resolveSibling(p.getFileName()+".preprocess.h");
            if(Files.exists(header,java.nio.file.LinkOption.NOFOLLOW_LINKS))throw new java.nio.file.FileAlreadyExistsException(header.toString());
            if(Files.exists(evidence,java.nio.file.LinkOption.NOFOLLOW_LINKS))
                throw new java.nio.file.FileAlreadyExistsException(evidence.toString());
            Files.writeString(p,trained.modelText(),StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
            trainedPipeline.exportHeader(header);
            Files.writeString(evidence,trainingEvidence(),StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
            status.setText("Model, preprocessing header and evidence exported. Apply this preprocessing before target inference.");
        }catch(Exception e){failure(e);}
    }
    private void generateApp() {
        try{
            DirectoryDialog folder=new DirectoryDialog(getSite().getShell());
            folder.setText("Choose parent directory for trained AI application");
            String selected=folder.open();if(selected==null)return;
            InputDialog name=new InputDialog(getSite().getShell(),"New application",
                    "Choose a new application folder name.","zew-ai-trained",
                    v->v.matches("[A-Za-z][A-Za-z0-9_-]{0,63}")?null:"Use a simple folder name.");
            if(name.open()!=Window.OK)return;
            Path target=Path.of(selected).toAbsolutePath().resolve(name.getValue());
            var model=trained.model();
            var pipeline=trainedPipeline;
            var waveformSnapshot=dspImport;
            String input=AiDataset.csv(data.rows().get(0).features());
            if(waveformSnapshot!=null&&!MessageDialog.openQuestion(getSite().getShell(),"Include raw test window?",
                    "The generated DSP project includes the first imported waveform window. Confirm you may copy this data into the new local project."))return;
            work("Generate trained application",monitor->{
                if(monitor.isCanceled())throw new java.util.concurrent.CancellationException();
                if(waveformSnapshot==null)
                    io.github.niwantha33.zew.core.AiZephyrProject.generate(model,target,input,pipeline);
                else io.github.niwantha33.zew.core.AiDspProject.generate(model,pipeline,waveformSnapshot,target);
                return ()->status.setText("Generated "+(waveformSnapshot==null?"feature":"raw DSP replay")
                    +" application: "+target+" — import and select board/SDK. No build or flash performed.");
            });
        }catch(Exception error){failure(error);}
    }
    private void replay() {
        try {
            Path p=choose("Replay current dataset using model","zewai",false);
            if(p==null)return;
            AiIntegerModel model=AiIntegerModel.load(p);
            var processed=AiSignalPipeline.apply(data,configFor(data.inputs()));
            var r=processed.replay(model,"all");
            report.setText("Offline replay • raw dataset "+data.sha256()+"\nprocessed dataset "+processed.sha256()+"\nmodel "+model.sha256()
                +"\ncorrect="+r.correct()+"/"+r.total()+"\nlabels="+r.labels()
                +"\nconfusion (actual rows, predicted columns)="+r.confusion()
                +"\n"+configFor(data.inputs()).recipe()+"\nNot independent validation if training rows are included.");
            status.setText("Recorded feature replay complete. No target was connected.");
        }catch(Exception e){failure(e);}
    }
    private static Spinner spinner(Composite parent,String title,int min,int max,int initial) {
        new Label(parent,SWT.NONE).setText(title);
        Spinner s=new Spinner(parent,SWT.BORDER);
        s.setMinimum(min);s.setMaximum(max);s.setSelection(initial);return s;
    }
    private static Canvas canvas(Composite parent,int height) {
        Canvas c=new Canvas(parent,SWT.DOUBLE_BUFFERED);
        GridData gd=new GridData(SWT.FILL,SWT.CENTER,true,false);gd.heightHint=height;
        c.setLayoutData(gd);return c;
    }
    private AiSignalPipeline.Config configFor(int n) {
        return new AiSignalPipeline.Config(n,gain.getSelection(),offset.getSelection(),window.getSelection());
    }
    private AiDatasetTrainer.Design design() {
        return new AiDatasetTrainer.Design(threshold.getSelection(),
                AiDatasetTrainer.Polarity.values()[polarity.getSelectionIndex()]);
    }
    private String trainingEvidence() {
        return "raw_dataset_sha256="+trainedRawSha+"\n"+trainedPipeline.recipe()+trained.report()
            +(dspImport==null?"":"waveform_sha256="+dspImport.waveformSha256()+"\nsample_period_us="+dspImport.periodUs()+"\ndsp=fft32-rms-bands-v1\n");
    }
    private void settingsChanged() {
        trained=null;trainedPipeline=null;report.setText("");
        signalRaw=new int[0];signalProcessed=new int[0];
        if(data!=null)try{
            var processed=AiSignalPipeline.apply(data,configFor(data.inputs()));
            String first=data.rows().get(0).session();
            int channel=Math.min(feature.getSelection(),data.inputs()-1);
            signalRaw=data.rows().stream().filter(r->r.session().equals(first)).limit(200)
                    .mapToInt(r->r.features()[channel]).toArray();
            signalProcessed=processed.rows().stream().filter(r->r.session().equals(first)).limit(200)
                    .mapToInt(r->r.features()[channel]).toArray();
        }catch(Exception error){failure(error);}
        signalChart.redraw();topology.redraw();trainingChart.redraw();controls();
    }
    private static void plot(GC gc,Canvas canvas,int[] a,int[] b,int max,String title) {
        var area=canvas.getClientArea();
        int w=area.width-42,h=area.height-45;
        if(w<40||h<20)return;
        gc.drawText(title,5,2,true);
        gc.drawText(Integer.toString(max),1,20,true);
        gc.drawText("0",6,20+h-10,true);
        gc.drawLine(30,20,30,20+h);gc.drawLine(30,20+h,30+w,20+h);
        var display=canvas.getDisplay();
        gc.setForeground(display.getSystemColor(SWT.COLOR_DARK_CYAN));
        line(gc,a,max,w,h);
        gc.setForeground(display.getSystemColor(SWT.COLOR_DARK_MAGENTA));
        line(gc,b,max,w,h);
        gc.setForeground(display.getSystemColor(SWT.COLOR_WIDGET_FOREGROUND));
        gc.drawText("Cyan: first series  |  Magenta: second series",30,23+h,true);
    }
    private static void line(GC gc,int[] series,int max,int w,int h) {
        if(series.length==0)return;
        int lastX=30,lastY=20+h-series[0]*h/max;
        gc.drawOval(lastX-2,lastY-2,4,4);
        for(int i=1;i<series.length;i++){
            int x=30+i*w/(series.length-1),y=20+h-series[i]*h/max;
            gc.drawLine(lastX,lastY,x,y);lastX=x;lastY=y;
        }
    }
    private void drawTopology(GC gc) {
        int width=topology.getClientArea().width;
        if(width<300)return;
        if(data==null){gc.drawText("Load a dataset to design the network.",8,8,true);return;}
        boolean full=trainingMode.getSelectionIndex()==1;
        int n=data.inputs(),h=full?hiddenUnits.getSelection():design().units(n),k=data.labels().size();
        String[] names={"INPUT: "+n,(full?"TRAINED ReLU: ":"FIXED ReLU: ")+h,"TRAINED OUTPUT: "+k};
        int block=(width-60)/3;
        for(int i=0;i<3;i++){
            int x=8+i*(block+20);
            gc.drawRoundRectangle(x,12,block,48,10,10);
            gc.drawText(names[i],x+5,24,true);
            if(i<2){gc.drawLine(x+block,36,x+block+17,36);
                gc.drawLine(x+block+17,36,x+block+12,31);gc.drawLine(x+block+17,36,x+block+12,41);}
        }
        gc.drawText("Parameters: "+(n*h+h*k+4*(h+k))+" bytes  |  MAC terms: "+(n*h+h*k),8,70,true);
    }
    private void drawTraining(GC gc) {
        var history=trained==null?java.util.List.<AiDatasetTrainer.Epoch>of():trained.history();
        int[] t=history.stream().mapToInt(e->100*e.trainCorrect()/e.trainTotal()).toArray();
        int[] v=history.stream().mapToInt(e->100*e.validationCorrect()/e.validationTotal()).toArray();
        plot(gc,trainingChart,t,v,100,"Training / validation accuracy (%) · epoch");
    }
    private void drawLive(GC gc) {
        var history=liveMonitor==null?java.util.List.<AiInferenceMonitor.Point>of():liveMonitor.snapshot().history();
        plot(gc,liveChart,history.stream().mapToInt(AiInferenceMonitor.Point::raw).toArray(),
             history.stream().mapToInt(AiInferenceMonitor.Point::processed).toArray(),127,
             "Live raw / processed feature · last 120 samples");
    }
    private void drawClasses(GC gc) {
        if(liveMonitor==null){gc.drawText("Prediction history will appear during capture.",8,8,true);return;}
        var snapshot=liveMonitor.snapshot();
        int[] classes=snapshot.history().stream().mapToInt(p->snapshot.labels().indexOf(p.predicted())).toArray();
        plot(gc,classChart,classes,new int[0],Math.max(1,snapshot.labels().size()-1),
                "Predicted class index · "+snapshot.labels());
    }
    private void updateLive(String prefix) {
        if(liveMonitor==null)return;
        var s=liveMonitor.snapshot();
        liveStatus.setText(prefix+" | Samples: "+s.samples()+" | Class: "+s.latestClass()
            +" | Scores: "+s.scores()+" | Counts "+s.labels()+": "+s.counts()
            +" | Host inference ns min/mean/max: "+s.minNanos()+"/"+s.meanNanos()+"/"+s.maxNanos());
        liveChart.redraw();classChart.redraw();body.layout(true,true);
    }
    private void startMonitor() {
        try {
            Path p=choose("Select live inference model","zewai",false);if(p==null)return;
            AiIntegerModel model=AiIntegerModel.load(p);
            InputDialog d=new InputDialog(getSite().getShell(),"Live host inference",
                    "Port, sample count, timeout seconds. Start local bridge after listening begins.",
                    "49170,100,60",value->{try{monitorConfig(value,model.inputs());return null;}
                                         catch(Exception error){return error.getMessage();}});
            if(d.open()!=Window.OK)return;
            var c=monitorConfig(d.getValue(),model.inputs());
            var pipeline=configFor(model.inputs());
            if(!MessageDialog.openQuestion(getSite().getShell(),"Confirm preprocessing",
                    "Confirm these settings match the model's training pipeline.\n"+pipeline.recipe()
                    +"\nThe model file does not include preprocessing metadata."))return;
            int channel=Math.min(feature.getSelection(),model.inputs()-1);
            var local=new AiInferenceMonitor(model,pipeline,channel);
            liveIdentity.setText("Model SHA-256: "+model.sha256()+" | feature "+channel
                +" | gain "+pipeline.gainPercent()+"% | offset "+pipeline.offset()+" | window "+pipeline.window());
            liveMonitor=local;liveComplete=false;updateLive("Waiting for sensor stream");
            work("Live inference on 127.0.0.1:"+c.port(),m->{
                AiSensorCapture.capture(c,m::isCanceled,local::accept);
                return ()->{liveComplete=true;updateLive("Complete host session");status.setText("Live host inference complete. No MCU timing measured.");};
            });
            var display=body.getDisplay();
            Job job=active;
            display.timerExec(100,new Runnable(){
                @Override public void run(){
                    if(body.isDisposed()||liveMonitor!=local)return;
                    if(active==job){updateLive("Receiving (provisional)");display.timerExec(100,this);}
                    else updateLive(liveComplete?"Complete host session":"Incomplete session — provisional");
                }
            });
        }catch(Exception error){failure(error);}
    }
    private static AiSensorCapture.Config monitorConfig(String text,int n) {
        String[] f=text.split(",",-1);
        if(f.length!=3)throw new IllegalArgumentException("Enter port, samples, timeout.");
        return new AiSensorCapture.Config(Integer.parseInt(f[0]),n,Integer.parseInt(f[1]),
                Integer.parseInt(f[2]),"monitor","validation","unlabelled");
    }
    private void importWaveform() {
        try{
            Path p=choose("Open signed normalized waveform CSV","csv",false);if(p==null)return;
            InputDialog d=new InputDialog(getSite().getShell(),"Waveform period",
                "Uniform sample period in microseconds (1..10000000). Complete 32-sample windows only.",
                "1000",value->{try{long v=Long.parseLong(value);return v>=1&&v<=10000000?null:"Outside range";}
                    catch(NumberFormatException error){return "Enter integer microseconds.";}});
            if(d.open()!=Window.OK)return;
            if(data!=null&&!MessageDialog.openQuestion(getSite().getShell(),"Replace dataset?",
                    "Import replaces the current dataset after successful feature extraction. Continue?"))return;
            long period=Long.parseLong(d.getValue());
            work("Extract waveform features",m->{
                var result=AiDspFeatures.importWaveform(p,period);
                return ()->{refresh(result.dataset());dspImport=result;spectrumChart.redraw();status.setText("Imported "+result.windows()
                    +" DSP windows, sample period "+result.periodUs()
                    +" us. Keep waveform and period evidence; generated models consume extracted features.");};
            });
        }catch(Exception error){failure(error);}
    }
    private void drawSpectrum(GC gc){
        if(dspImport==null){gc.drawText("Import a waveform to inspect its first-window spectrum.",5,5,true);return;}
        var rect=spectrumChart.getClientArea();int w=rect.width-48,h=rect.height-45;
        if(w<60||h<20)return;
        long[] p=dspImport.firstSpectrum().power();
        long max=Math.max(1,java.util.Arrays.stream(p).max().orElse(1));
        gc.drawText("FFT power · rectangular window · bin width "
            +String.format(java.util.Locale.ROOT,"%.3f Hz",1000000.0/(32*dspImport.periodUs())),5,2,true);
        gc.drawLine(30,20,30,20+h);gc.drawLine(30,20+h,30+w,20+h);
        for(int i=0;i<p.length;i++){
            int x=31+i*w/p.length,bar=(int)(h*p[i]/max);
            gc.setBackground(spectrumChart.getDisplay().getSystemColor(i==0?SWT.COLOR_GRAY:
                i<=3?SWT.COLOR_DARK_CYAN:i<=7?SWT.COLOR_DARK_MAGENTA:SWT.COLOR_DARK_GREEN));
            gc.fillRectangle(x,20+h-bar,Math.max(1,w/p.length-3),bar);
        }
        gc.drawText("0 (DC)       bins 1–3 / 4–7 / 8–16       Nyquist",30,23+h,true);
    }
    private void exportDsp() {
        try{
            Path p=choose("Export original FFT/RMS C header","h",true);
            if(p!=null){AiDspFeatures.exportHeader(p);status.setText("DSP header exported; call on complete signed 32-sample windows before inference.");}
        }catch(Exception error){failure(error);}
    }
    private void drawTarget(GC gc) {
        if(targetMonitor==null){gc.drawText("Awaiting target telemetry.",8,8,true);return;}
        var history=targetMonitor.snapshot().history();
        var rect=targetChart.getClientArea();
        int w=rect.width-60,h=rect.height-45;
        if(w<30||h<20||history.isEmpty())return;
        double max=Math.max(1,history.stream().mapToDouble(AiTargetTelemetry.Point::microseconds).max().orElse(1));
        gc.drawText("Target-reported elapsed µs · recent samples",5,2,true);
        gc.drawLine(42,20,42,20+h);gc.drawLine(42,20+h,42+w,20+h);
        gc.drawText(String.format(java.util.Locale.ROOT,"%.2f",max),1,20,true);
        gc.drawText("0",1,20+h-10,true);
        for(int i=0;i<history.size();i++){
            var p=history.get(i);
            int x=42+i*w/Math.max(1,history.size()-1);
            int y=20+h-(int)(h*p.microseconds()/max);
            if(i>0){
                int prev=42+(i-1)*w/Math.max(1,history.size()-1);
                int py=20+h-(int)(h*history.get(i-1).microseconds()/max);
                gc.drawLine(prev,py,x,y);
            }
            gc.setForeground(targetChart.getDisplay().getSystemColor(p.match()?SWT.COLOR_DARK_GREEN:SWT.COLOR_RED));
            gc.drawOval(x-3,y-3,6,6);
            gc.setForeground(targetChart.getDisplay().getSystemColor(SWT.COLOR_WIDGET_FOREGROUND));
        }
        gc.drawText("Green: exact reference match | Red: mismatch",42,23+h,true);
    }
    private void updateTarget(String prefix){
        var s=targetMonitor.snapshot();
        String latest=s.history().isEmpty()?"waiting":s.history().get(s.history().size()-1).predicted();
        targetStatus.setText(prefix+" | Samples "+s.samples()+" | Mismatches "+s.mismatches()
                +" | Last class "+latest+" | Scope "+s.scope()+" | Counter Hz "+s.frequencyHz()
                +" | Cycles min/mean/max "+s.minCycles()+"/"
                +String.format(java.util.Locale.ROOT,"%.1f",s.meanCycles())+"/"+s.maxCycles());
        targetChart.redraw();body.layout(true,true);
    }
    private void startTarget(){
        try{
            Path p=choose("Select exact target model","zewai",false);if(p==null)return;
            var model=AiIntegerModel.load(p);
            InputDialog d=new InputDialog(getSite().getShell(),"Target telemetry",
                "Port, sample count, timeout seconds. Start bridge then run target. Generated app emits three frames.",
                "49171,3,60",value->{try{targetConfig(value);return null;}catch(Exception e){return e.getMessage();}});
            if(d.open()!=Window.OK)return;
            int[] c=targetConfig(d.getValue());var local=new AiTargetTelemetry(model);
            targetMonitor=local;targetComplete=false;updateTarget("Waiting for "+model.sha256());
            work("Target telemetry on 127.0.0.1:"+c[0],m->{
                local.listen(c[0],c[1],c[2],m::isCanceled);
                return ()->{targetComplete=true;updateTarget(local.snapshot().mismatches()==0
                    ?"Complete — reference matched":"Complete — numerical mismatches");
                    status.setText("Target-reported data received; not hardware attestation.");};
            });
            var display=body.getDisplay();Job job=active;
            display.timerExec(100,new Runnable(){
                @Override public void run(){
                    if(body.isDisposed()||targetMonitor!=local)return;
                    if(active==job){updateTarget("Receiving — provisional");display.timerExec(100,this);}
                    else if(!targetComplete)updateTarget("Incomplete — provisional");
                }
            });
        }catch(Exception error){failure(error);}
    }
    private static int[] targetConfig(String text){
        String[] f=text.split(",",-1);
        if(f.length!=3)throw new IllegalArgumentException("Enter port, count, timeout.");
        int[] v=java.util.Arrays.stream(f).mapToInt(Integer::parseInt).toArray();
        if(v[0]<1024||v[0]>65535||v[1]<1||v[1]>2048||v[2]<1||v[2]>120)
            throw new IllegalArgumentException("Port 1024..65535, count 1..2048, timeout 1..120.");
        return v;
    }
    private void capture() {
        String template="49170,4,100,30,sessionA,train,normal";
        InputDialog dialog=new InputDialog(getSite().getShell(),"Loopback sensor capture",
            "Enter port,features,samples,timeout seconds,session,split,label. "
            +"Start the local bridge after capture starts. Successful capture replaces current dataset; save it first.",
            template,value->{try{config(value);return null;}catch(Exception e){return e.getMessage();}});
        if(dialog.open()!=Window.OK)return;
        if(data!=null&&!MessageDialog.openQuestion(getSite().getShell(),"Replace dataset?",
                "Successful capture replaces the current dataset. Continue?"))return;
        AiSensorCapture.Config c=config(dialog.getValue());
        work("Listening on 127.0.0.1:"+c.port(), monitor->{
            AiDataset result=AiSensorCapture.capture(c,monitor::isCanceled);
            return ()->{refresh(result);status.setText("Capture complete. Save the labelled session or merge other sessions.");};
        });
    }
    private static AiSensorCapture.Config config(String text) {
        String[] f=text.split(",",-1);
        if(f.length!=7)throw new IllegalArgumentException("Enter exactly seven capture fields.");
        return new AiSensorCapture.Config(Integer.parseInt(f[0]),Integer.parseInt(f[1]),
                Integer.parseInt(f[2]),Integer.parseInt(f[3]),f[4],f[5],f[6]);
    }
    @FunctionalInterface private interface Task {
        Runnable run(org.eclipse.core.runtime.IProgressMonitor monitor)throws Exception;
    }
    private void work(String title,Task task) {
        if(active!=null)return;
        var display=body.getDisplay();
        var completion=new java.util.concurrent.atomic.AtomicReference<Runnable>();
        Job job=new Job(title){
            @Override protected IStatus run(org.eclipse.core.runtime.IProgressMonitor monitor){
                if(monitor.isCanceled())return Status.CANCEL_STATUS;
                try {
                    completion.set(task.run(monitor));
                    return monitor.isCanceled()?Status.CANCEL_STATUS:Status.OK_STATUS;
                } catch(CancellationException e){
                    return Status.CANCEL_STATUS;
                } catch(Exception e){
                    return new Status(IStatus.ERROR,Activator.ID,"Operation refused: "+e.getMessage(),e);
                }
            }
        };
        // The job completion callback also handles jobs cancelled before their run method starts.
        // Only the SWT thread changes active, controls or the selected dataset.
        job.addJobChangeListener(new org.eclipse.core.runtime.jobs.JobChangeAdapter(){
            @Override public void done(org.eclipse.core.runtime.jobs.IJobChangeEvent event){
                IStatus result=event.getResult();
                if(display.isDisposed())return;
                try{
                    display.asyncExec(()->{
                        if(body.isDisposed()||active!=job)return;
                        active=null;
                        if(result==null||result.getSeverity()==IStatus.CANCEL)
                            status.setText("Cancelled; no new result activated. Inspect any newly created files.");
                        else if(!result.isOK())status.setText(result.getMessage());
                        else if(completion.get()!=null)completion.get().run();
                        controls();body.layout(true,true);
                    });
                }catch(org.eclipse.swt.SWTException e){
                    if(e.code!=SWT.ERROR_DEVICE_DISPOSED)throw e;
                }
            }
        });
        active=job;controls();status.setText(title+"…");job.schedule();
    }
    private void failure(Exception e) {
        status.setText("Operation refused: "+e.getMessage());body.layout(true,true);
    }
    @Override public void dispose(){if(active!=null)active.cancel();super.dispose();}
    @Override public void setFocus(){if(open!=null&&!open.isDisposed())open.setFocus();}
}
