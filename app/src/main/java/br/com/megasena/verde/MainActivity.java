package br.com.megasena.verde;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.*;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;

public class MainActivity extends Activity {
    static final int GREEN=Color.rgb(18,145,74);
    static final int DARK=Color.rgb(16,67,43);
    static final int TEXT=Color.rgb(35,45,40);

    LinearLayout root,content,results;
    TextView status;
    ProgressBar progress;
    MegaEngine.Model model;
    java.util.concurrent.ExecutorService executor=java.util.concurrent.Executors.newSingleThreadExecutor();

    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        ScrollView sv=new ScrollView(this);
        root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(20,20,20,30);
        sv.addView(root);setContentView(sv);

        TextView title=tv("☘ MEGA ESTUDO",24,true,DARK);
        root.addView(title);
        root.addView(tv("Grupo Campeão Histórico de 20 • aplicativo independente",14,false,TEXT));

        Button load=button("SELECIONAR TXT DE RESULTADOS");
        root.addView(load,new LinearLayout.LayoutParams(-1,64));

        status=tv("Carregue o TXT da Mega-Sena.",14,true,TEXT);root.addView(status);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);progress.setVisibility(View.GONE);root.addView(progress,new LinearLayout.LayoutParams(-1,18));

        Button run=button("PROCURAR GRUPO CAMPEÃO DE 20");
        root.addView(run,new LinearLayout.LayoutParams(-1,72));

        content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);root.addView(content);
        results=new LinearLayout(this);results.setOrientation(LinearLayout.VERTICAL);content.addView(results);

        content.addView(tv(
            "Motor: constrói grupos por várias sementes, mede dezenas e duplas, faz backtest em todos os concursos e refina por trocas. Classificação: Sena > Quina > Quadra > Terno > cobertura total.",
            14,false,TEXT));

        load.setOnClickListener(v->{
            Intent it=new Intent(Intent.ACTION_OPEN_DOCUMENT);
            it.setType("text/*");it.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(it,101);
        });

        run.setOnClickListener(v->{
            if(model==null){toast("Primeiro carregue o TXT da Mega-Sena.");return;}
            run.setEnabled(false);results.removeAllViews();progress.setVisibility(View.VISIBLE);
            status.setText("Iniciando busca do grupo campeão de 20...");

            executor.submit(()->{
                try{
                    MegaEngine.Group20ChampionResult r=MegaEngine.standaloneChampion20(model,msg->runOnUiThread(()->status.setText(msg)));
                    runOnUiThread(()->{
                        progress.setVisibility(View.GONE);run.setEnabled(true);
                        status.setText("Concluído.");
                        results.addView(tv(r.report,14,false,TEXT));
                        results.addView(volante20(r.group20));

                        Button pdf=button("SALVAR PDF DO ESTUDO");
                        results.addView(pdf,new LinearLayout.LayoutParams(-1,62));
                        pdf.setOnClickListener(x->savePdf(r));
                    });
                }catch(Exception e){
                    runOnUiThread(()->{
                        progress.setVisibility(View.GONE);run.setEnabled(true);
                        status.setText("Erro: "+e.getMessage());
                    });
                }
            });
        });
    }

    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode==101&&resultCode==RESULT_OK&&data!=null&&data.getData()!=null){
            Uri uri=data.getData();
            try{
                getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);
            }catch(Exception ignored){}
            try(InputStream in=getContentResolver().openInputStream(uri)){
                ArrayList<int[]> draws=MegaEngine.parseTxt(in);
                model=new MegaEngine.Model(draws);
                status.setText("TXT carregado: "+draws.size()+" concursos. Último: "+fmt(draws.get(draws.size()-1)));
            }catch(Exception e){status.setText("Erro ao ler TXT: "+e.getMessage());}
        }
    }

    LinearLayout volante20(int[] nums){
        HashSet<Integer>s=new HashSet<>();for(int n:nums)s.add(n);
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(4,14,4,14);
        for(int r=0;r<6;r++){
            LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);
            for(int c=0;c<10;c++){
                int n=r*10+c+1;
                TextView t=tv(String.format(Locale.US,"%02d",n),12,true,s.contains(n)?Color.WHITE:TEXT);
                t.setGravity(Gravity.CENTER);t.setBackgroundColor(s.contains(n)?GREEN:Color.rgb(235,242,237));
                row.addView(t,new LinearLayout.LayoutParams(0,42,1));
            }
            box.addView(row);
        }
        return box;
    }

    void savePdf(MegaEngine.Group20ChampionResult r){
        try{
            PdfDocument doc=new PdfDocument();
            PdfDocument.PageInfo info=new PdfDocument.PageInfo.Builder(595,842,1).create();
            PdfDocument.Page page=doc.startPage(info);
            Canvas c=page.getCanvas();Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(DARK);p.setTextSize(22);p.setTypeface(Typeface.DEFAULT_BOLD);
            c.drawText("☘ MEGA ESTUDO",28,42,p);
            p.setColor(TEXT);p.setTextSize(10);p.setTypeface(Typeface.DEFAULT);
            int y=76;
            for(String line:r.report.split("\\n")){
                String s=line;
                while(s.length()>88){
                    c.drawText(s.substring(0,88),28,y,p);y+=13;s=s.substring(88);
                    if(y>805)break;
                }
                if(y>805)break;
                c.drawText(s,28,y,p);y+=13;
            }
            doc.finishPage(page);

            String name="MEGA_SENA_GRUPO_CAMPEAO_20_"+System.currentTimeMillis()+".pdf";
            OutputStream out;
            if(Build.VERSION.SDK_INT>=29){
                ContentValues v=new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME,name);
                v.put(MediaStore.Downloads.MIME_TYPE,"application/pdf");
                v.put(MediaStore.Downloads.RELATIVE_PATH,"Download/MEGA_SENA_PDF");
                Uri uri=getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,v);
                out=getContentResolver().openOutputStream(uri);
            }else{
                File dir=new File(getExternalFilesDir(null),"MEGA_SENA_PDF");dir.mkdirs();
                out=new FileOutputStream(new File(dir,name));
            }
            doc.writeTo(out);out.close();doc.close();toast("PDF salvo.");
        }catch(Exception e){status.setText("Erro no PDF: "+e.getMessage());}
    }

    Button button(String s){Button b=new Button(this);b.setText(s);b.setTextColor(Color.WHITE);b.setBackgroundColor(GREEN);return b;}
    TextView tv(String s,int size,boolean bold,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setPadding(8,10,8,10);if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);return t;}
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    String fmt(int[] a){StringBuilder s=new StringBuilder();for(int n:a){if(s.length()>0)s.append(" ");s.append(String.format(Locale.US,"%02d",n));}return s.toString();}
}
