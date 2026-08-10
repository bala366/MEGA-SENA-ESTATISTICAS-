package br.com.megasena.verde;

import java.util.*;
import java.io.*;

public final class MegaEngine {
    private MegaEngine(){}

    public interface Progress { void onProgress(String message); }

    public static final class PairStat {
        public final int a,b,together,failTogether,currentGap,currentRun;
        public final double recentScore,evolutionScore,totalScore;
        PairStat(int a,int b,int together,int failTogether,int currentGap,int currentRun,
                 double recentScore,double evolutionScore,double totalScore){
            this.a=a;this.b=b;this.together=together;this.failTogether=failTogether;
            this.currentGap=currentGap;this.currentRun=currentRun;
            this.recentScore=recentScore;this.evolutionScore=evolutionScore;this.totalScore=totalScore;
        }
    }

    public static final class Candidate {
        public final int[] game;
        public final double score,perimeterScore,pairScore,trendScore,patternScore;
        public final int patternHits,currentQuadraDistance;
        Candidate(int[] game,double score,double perimeterScore,double pairScore,double trendScore,
                  double patternScore,int patternHits,int currentQuadraDistance){
            this.game=game;this.score=score;this.perimeterScore=perimeterScore;this.pairScore=pairScore;
            this.trendScore=trendScore;this.patternScore=patternScore;this.patternHits=patternHits;
            this.currentQuadraDistance=currentQuadraDistance;
        }
    }

    public static final class Model {
        public final List<int[]> draws;
        public final int[] freqAll=new int[61],freqRecent=new int[61],gap=new int[61];
        public final int[][] pairAll=new int[61][61],pairRecent=new int[61][61];
        public final Map<Integer,Integer> perimeter4to6=new TreeMap<>();
        public final int perimeterMode;
        public final double perimeterMean;
        public final double meanSum;
        public final int modeEven,modeLow,modeDecades;

        public Model(List<int[]> draws){
            if(draws==null||draws.size()<10)throw new IllegalArgumentException("Base insuficiente");
            this.draws=draws;

            long sumTotal=0;
            Map<Integer,Integer> evenHist=new HashMap<>(),lowHist=new HashMap<>(),decHist=new HashMap<>();
            int recentStart=Math.max(0,draws.size()-80);

            for(int i=0;i<draws.size();i++){
                int[] d=draws.get(i);
                int sum=0,even=0,low=0;
                boolean[] decadeSeen=new boolean[6];
                for(int n:d){
                    freqAll[n]++;sum+=n;if(n%2==0)even++;if(n<=30)low++;
                    decadeSeen[(n-1)/10]=true;
                    if(i>=recentStart)freqRecent[n]++;
                }
                int decades=0;for(boolean b:decadeSeen)if(b)decades++;
                bump(evenHist,even);bump(lowHist,low);bump(decHist,decades);
                sumTotal+=sum;

                for(int a=0;a<d.length;a++)for(int b=a+1;b<d.length;b++){
                    int x=Math.min(d[a],d[b]),y=Math.max(d[a],d[b]);
                    pairAll[x][y]++;
                    if(i>=recentStart)pairRecent[x][y]++;
                }
            }

            for(int n=1;n<=60;n++){
                gap[n]=draws.size();
                for(int i=draws.size()-1;i>=0;i--){
                    if(contains(draws.get(i),n)){gap[n]=draws.size()-1-i;break;}
                }
            }

            meanSum=sumTotal/(double)draws.size();
            modeEven=mode(evenHist);modeLow=mode(lowHist);modeDecades=mode(decHist);

            buildQuadraPerimeter();
            perimeterMode=mode(perimeter4to6);
            perimeterMean=mean(perimeter4to6);
        }

        private void buildQuadraPerimeter(){
            // For each historical winning result, find nearest previous contest
            // where the same 6-number game would already have scored at least 4.
            for(int j=1;j<draws.size();j++){
                int[] target=draws.get(j);
                for(int i=j-1;i>=0;i--){
                    if(overlap(target,draws.get(i))>=4){
                        int dist=j-i;
                        perimeter4to6.put(dist,perimeter4to6.getOrDefault(dist,0)+1);
                        break;
                    }
                }
            }
        }
    }

    public static List<PairStat> allPairStats(Model m){
        ArrayList<PairStat> out=new ArrayList<>(1770);
        for(int a=1;a<=60;a++)for(int b=a+1;b<=60;b++){
            int together=m.pairAll[a][b], failTogether=0, gap=0, run=0;
            boolean lastTogether=false;
            for(int i=m.draws.size()-1;i>=0;i--){
                boolean t=contains(m.draws.get(i),a)&&contains(m.draws.get(i),b);
                if(!t)failTogether++;
                if(i==m.draws.size()-1)lastTogether=t;
                if(!t && gap==m.draws.size()-1-i)gap++;
                else if(t && gap==0)break;
            }
            for(int i=m.draws.size()-1;i>=0;i--){
                boolean t=contains(m.draws.get(i),a)&&contains(m.draws.get(i),b);
                if(t==lastTogether)run++;else break;
            }
            double recent=m.pairRecent[a][b]*2.2;
            double evolution=(gap>=3?Math.min(8,gap)*1.3:0)+(together>0?Math.log1p(together):0);
            double total=recent+evolution+together*0.12;
            out.add(new PairStat(a,b,together,failTogether,gap,run,recent,evolution,total));
        }
        out.sort((x,y)->Double.compare(y.totalScore,x.totalScore));
        return out;
    }

    public static int[] topNumberPool(Model m,int size){
        ArrayList<Integer> nums=new ArrayList<>();
        for(int n=1;n<=60;n++)nums.add(n);
        nums.sort((a,b)->Double.compare(numberTrend(m,b),numberTrend(m,a)));
        size=Math.max(12,Math.min(size,60));
        int[] p=new int[size];for(int i=0;i<size;i++)p[i]=nums.get(i);Arrays.sort(p);return p;
    }

    public static double numberTrend(Model m,int n){
        double recent=m.freqRecent[n]*1.6;
        double hist=m.freqAll[n]*0.15;
        double gapBonus=Math.min(10,m.gap[n])*0.55;
        return recent+hist+gapBonus;
    }

    public static List<Candidate> generateChampion(Model m,int topK,boolean focusPerimeter,Progress progress){
        // Layer 1: all 1,770 pairs
        List<PairStat> pairs=allPairStats(m);
        double[][] pairScore=new double[61][61];
        for(PairStat p:pairs)pairScore[p.a][p.b]=p.totalScore;

        // Layer 2: candidate pool of 32 numbers by individual trend.
        // C(32,6)=906,192 candidates: feasible on phone and still broad.
        int[] pool=topNumberPool(m,32);
        PriorityQueue<Candidate> pq=new PriorityQueue<>(Comparator.comparingDouble(c->c.score));
        long[] done={0};
        combine(pool,6,0,0,new int[6],m,pairScore,pq,topK,focusPerimeter,progress,done,906192);
        ArrayList<Candidate> out=new ArrayList<>(pq);
        out.sort((a,b)->Double.compare(b.score,a.score));
        return out;
    }

    private static void combine(int[] pool,int k,int idx,int chosen,int[] cur,Model m,double[][] pairScore,
                                PriorityQueue<Candidate> pq,int topK,boolean focusPerimeter,Progress progress,
                                long[] done,long total){
        if(chosen==k){
            int[] game=cur.clone();Arrays.sort(game);
            Candidate c=score(m,game,pairScore,focusPerimeter);
            offer(pq,c,topK);done[0]++;
            if(progress!=null&&done[0]%25000==0)progress.onProgress(done[0]+" / "+total+" jogos candidatos");
            return;
        }
        int need=k-chosen;
        for(int i=idx;i<=pool.length-need;i++){
            cur[chosen]=pool[i];
            combine(pool,k,i+1,chosen+1,cur,m,pairScore,pq,topK,focusPerimeter,progress,done,total);
        }
    }

    public static Candidate score(Model m,int[] g,double[][] pairScore,boolean focusPerimeter){
        double pscore=0;int pc=0;
        for(int i=0;i<6;i++)for(int j=i+1;j<6;j++){
            int a=Math.min(g[i],g[j]),b=Math.max(g[i],g[j]);
            pscore+=pairScore[a][b];pc++;
        }
        pscore/=Math.max(1,pc);

        double trend=0;for(int n:g)trend+=numberTrend(m,n);trend/=6.0;

        int sum=0,even=0,low=0;boolean[] decadeSeen=new boolean[6];
        for(int n:g){sum+=n;if(n%2==0)even++;if(n<=30)low++;decadeSeen[(n-1)/10]=true;}
        int decades=0;for(boolean b:decadeSeen)if(b)decades++;

        int hits=0;double patt=0;
        if(Math.abs(sum-m.meanSum)<=35){patt+=3;hits++;}
        if(Math.abs(even-m.modeEven)<=1){patt+=2.5;hits++;}
        if(Math.abs(low-m.modeLow)<=1){patt+=2.2;hits++;}
        if(Math.abs(decades-m.modeDecades)<=1){patt+=2.0;hits++;}

        // Avoid very tight clustering.
        int maxGap=0;for(int i=1;i<6;i++)maxGap=Math.max(maxGap,g[i]-g[i-1]);
        if(maxGap<=20){patt+=1.5;hits++;}

        // perimeter from most recent 4+ hit vs historical 4->6 distribution
        int currentDist=999;
        for(int i=m.draws.size()-1;i>=0;i--){
            if(overlap(g,m.draws.get(i))>=4){currentDist=m.draws.size()-i;break;}
        }
        int total=0,near=0;
        for(int v:m.perimeter4to6.values())total+=v;
        if(currentDist!=999){
            for(int d=Math.max(1,currentDist-1);d<=currentDist+1;d++)near+=m.perimeter4to6.getOrDefault(d,0);
        }
        double local=total==0?0:near/(double)total;
        double modeFit=currentDist==999?0:1.0/(1.0+Math.abs(currentDist-m.perimeterMode));
        double perimeter=Math.min(1.0,local*8.0*0.6+modeFit*0.4);

        // consensus / champion layers
        double totalScore = pscore*0.55 + trend*0.28 + patt*1.8 + perimeter*(focusPerimeter?18.0:6.0);

        // historical exact result penalty
        for(int[] d:m.draws)if(Arrays.equals(d,g)){totalScore-=25;break;}

        return new Candidate(g,totalScore,perimeter,pscore,trend,patt,hits,currentDist);
    }


    public static List<Candidate> generateFromGroup20(Model m,int[] group20,int topK,boolean focusPerimeter,Progress progress){
        if(group20==null||group20.length!=20)throw new IllegalArgumentException("O grupo precisa ter exatamente 20 dezenas");
        int[] g=group20.clone();
        Arrays.sort(g);
        boolean[] seen=new boolean[61];
        for(int n:g){
            if(n<1||n>60||seen[n])throw new IllegalArgumentException("As 20 dezenas devem ser únicas e estar entre 01 e 60");
            seen[n]=true;
        }

        List<PairStat> pairs=allPairStats(m);
        double[][] pairScore=new double[61][61];
        for(PairStat p:pairs)pairScore[p.a][p.b]=p.totalScore;

        PriorityQueue<Candidate> pq=new PriorityQueue<>(Comparator.comparingDouble(c->c.score));
        long[] done={0};
        combineGroup20(g,6,0,0,new int[6],m,pairScore,pq,topK,focusPerimeter,progress,done,38760);
        ArrayList<Candidate> out=new ArrayList<>(pq);
        out.sort((a,b)->Double.compare(b.score,a.score));
        return out;
    }

    private static void combineGroup20(int[] pool,int k,int idx,int chosen,int[] cur,Model m,double[][] pairScore,
                                       PriorityQueue<Candidate> pq,int topK,boolean focusPerimeter,Progress progress,
                                       long[] done,long total){
        if(chosen==k){
            int[] game=cur.clone();
            Arrays.sort(game);
            Candidate c=score(m,game,pairScore,focusPerimeter);
            offer(pq,c,topK);
            done[0]++;
            if(progress!=null&&done[0]%5000==0)progress.onProgress(done[0]+" / "+total+" jogos do grupo de 20");
            return;
        }
        int need=k-chosen;
        for(int i=idx;i<=pool.length-need;i++){
            cur[chosen]=pool[i];
            combineGroup20(pool,k,i+1,chosen+1,cur,m,pairScore,pq,topK,focusPerimeter,progress,done,total);
        }
    }

    private static void offer(PriorityQueue<Candidate> pq,Candidate c,int k){
        if(pq.size()<k)pq.offer(c);
        else if(c.score>pq.peek().score){pq.poll();pq.offer(c);}
    }


    public static ArrayList<int[]> parseTxt(InputStream in) throws IOException {
        if(in==null)throw new IOException("Arquivo TXT não disponível.");

        ArrayList<int[]> draws=new ArrayList<>();
        BufferedReader br=new BufferedReader(new InputStreamReader(in,"UTF-8"));

        String line;
        while((line=br.readLine())!=null){
            line=line.replace("\uFEFF","").trim();
            if(line.isEmpty())continue;

            int[] draw=parseDrawLine(line);
            if(draw!=null)draws.add(draw);
        }

        if(draws.size()<10){
            throw new IOException(
                "Não encontrei concursos suficientes no TXT. Encontrados: "+draws.size()
            );
        }

        return draws;
    }

    public static int[] parseDrawLine(String line){
        if(line==null)return null;
        String[] parts=line.trim().split("[^0-9]+");
        ArrayList<Integer> vals=new ArrayList<>();
        for(String p:parts)if(!p.isEmpty())try{vals.add(Integer.parseInt(p));}catch(Exception ignored){}
        for(int start=vals.size()-6;start>=0;start--){
            int[] a=new int[6];boolean[] seen=new boolean[61];boolean ok=true;
            for(int j=0;j<6;j++){
                int n=vals.get(start+j);
                if(n<1||n>60||seen[n]){ok=false;break;}
                seen[n]=true;a[j]=n;
            }
            if(ok){Arrays.sort(a);return a;}
        }
        return null;
    }

    public static int overlap(int[] a,int[] b){
        int i=0,j=0,c=0;
        while(i<a.length&&j<b.length){
            if(a[i]==b[j]){c++;i++;j++;}
            else if(a[i]<b[j])i++;else j++;
        }
        return c;
    }
    static boolean contains(int[] a,int n){return Arrays.binarySearch(a,n)>=0;}
    static void bump(Map<Integer,Integer>m,int v){m.put(v,m.getOrDefault(v,0)+1);}
    static int mode(Map<Integer,Integer>m){
        int best=0,bc=-1;
        for(Map.Entry<Integer,Integer>e:m.entrySet())if(e.getValue()>bc){bc=e.getValue();best=e.getKey();}
        return best;
    }
    static double mean(Map<Integer,Integer>m){
        long n=0,s=0;for(Map.Entry<Integer,Integer>e:m.entrySet()){n+=e.getValue();s+=(long)e.getKey()*e.getValue();}
        return n==0?0:s/(double)n;
    }

    // ================= MÓDULOS AVANÇADOS 3–15 =================

    public interface GameGenerator { int[] generate(Model m); }

    public static final class BacktestResult {
        public final int tests,best;
        public final int[] hits;
        public final double average;
        BacktestResult(int tests,int best,int[]hits,double average){
            this.tests=tests;this.best=best;this.hits=hits;this.average=average;
        }
        public String summary(){
            StringBuilder s=new StringBuilder("BACKTEST SEM OLHAR O FUTURO\n");
            s.append("Testes: ").append(tests)
             .append(" • média: ").append(String.format(Locale.US,"%.2f",average))
             .append(" • melhor: ").append(best).append("\n")
             .append("Quadras: ").append(hits[4]).append("\n")
             .append("Quinas: ").append(hits[5]).append("\n")
             .append("Senas: ").append(hits[6]).append("\n");
            return s.toString();
        }
    }

    public static BacktestResult backtest(Model m,int maxTests,GameGenerator g){
        int start=Math.max(20,m.draws.size()-Math.max(5,maxTests));
        int tests=0,best=0,sum=0;int[] hc=new int[7];
        for(int t=start;t<m.draws.size();t++){
            try{
                ArrayList<int[]> h=new ArrayList<>();
                for(int i=0;i<t;i++)h.add(m.draws.get(i));
                Model pm=new Model(h);
                int[] game=g.generate(pm);
                if(game==null||game.length!=6)continue;
                int hit=overlap(game,m.draws.get(t));
                hc[hit]++;sum+=hit;best=Math.max(best,hit);tests++;
            }catch(Exception ignored){}
        }
        return new BacktestResult(tests,best,hc,tests==0?0:sum/(double)tests);
    }

    public static final class SimpleResult {
        public final Candidate game;
        public final String report;
        public SimpleResult(Candidate game,String report){this.game=game;this.report=report;}
    }

    static double[][] pairScoreMatrix(Model m){
        double[][] a=new double[61][61];
        for(PairStat p:allPairStats(m))a[p.a][p.b]=p.totalScore;
        return a;
    }

    static Candidate cand(Model m,int[] g,boolean focus){
        int[] x=g.clone();Arrays.sort(x);
        return score(m,x,pairScoreMatrix(m),focus);
    }

    static String fgame(int[] g){
        StringBuilder s=new StringBuilder();
        for(int n:g){if(s.length()>0)s.append(' ');s.append(String.format(Locale.US,"%02d",n));}
        return s.toString();
    }

    static String fpair(PairStat p){
        return String.format(Locale.US,"%02d-%02d",p.a,p.b);
    }

    static int[] setToGame(Collection<Integer> c){
        int[] g=new int[6];int i=0;
        for(int n:c){if(i>=6)break;g[i++]=n;}
        if(i<6)throw new IllegalArgumentException("Não fechou 6 dezenas.");
        Arrays.sort(g);return g;
    }

    static boolean historicExact(Model m,int[] g){
        for(int[] d:m.draws)if(Arrays.equals(d,g))return true;
        return false;
    }

    static int[] validatePool(int[] pool,int min){
        if(pool==null||pool.length<min)throw new IllegalArgumentException("Universo insuficiente.");
        boolean[] seen=new boolean[61];
        int[] p=pool.clone();
        for(int n:p){
            if(n<1||n>60||seen[n])throw new IllegalArgumentException("Dezenas inválidas ou repetidas.");
            seen[n]=true;
        }
        Arrays.sort(p);return p;
    }

    public static List<Candidate> generateFromPool(Model m,int[] pool,int topK,boolean focus,Progress progress){
        int[] p=validatePool(pool,6);
        PriorityQueue<Candidate> pq=new PriorityQueue<>(Comparator.comparingDouble(c->c.score));
        double[][] pair=pairScoreMatrix(m);
        long total=combCount(p.length,6),done=0;
        int n=p.length;
        for(int a=0;a<n-5;a++)for(int b=a+1;b<n-4;b++)for(int c=b+1;c<n-3;c++)
        for(int d=c+1;d<n-2;d++)for(int e=d+1;e<n-1;e++)for(int f=e+1;f<n;f++){
            int[] g={p[a],p[b],p[c],p[d],p[e],p[f]};
            offer(pq,score(m,g,pair,focus),topK);
            done++;
            if(progress!=null&&done%100000==0)progress.onProgress(done+" / "+total+" jogos");
        }
        ArrayList<Candidate> out=new ArrayList<>(pq);
        out.sort((x,y)->Double.compare(y.score,x.score));
        return out;
    }

    static long combCount(int n,int k){
        if(k<0||k>n)return 0;
        long r=1;
        for(int i=1;i<=k;i++)r=r*(n-k+i)/i;
        return r;
    }

    // M3 — Grupo 40
    public static List<Candidate> module3Group40(Model m,int[] group40,int topK,Progress p){
        int[] g=validatePool(group40,40);
        if(g.length!=40)throw new IllegalArgumentException("Digite exatamente 40 dezenas.");
        return generateFromPool(m,g,topK,true,p);
    }

    // M4 — Duque -> Quadra
    public static SimpleResult module4DuqueQuadra(Model m){
        List<PairStat> ps=allPairStats(m);
        PairStat p1=ps.get(0),p2=null;
        for(PairStat q:ps){
            if(q.a!=p1.a&&q.a!=p1.b&&q.b!=p1.a&&q.b!=p1.b){p2=q;break;}
        }
        LinkedHashSet<Integer> s=new LinkedHashSet<>();
        s.add(p1.a);s.add(p1.b);s.add(p2.a);s.add(p2.b);
        for(int n:topNumberPool(m,25)){if(s.size()>=6)break;s.add(n);}
        int[] g=setToGame(s);
        Candidate c=cand(m,g,true);
        return new SimpleResult(c,
            "DUQUE CAMPEÃO: "+fpair(p1)+"\n"+
            "SEGUNDO DUQUE: "+fpair(p2)+"\n"+
            "QUADRA NÚCLEO: "+String.format(Locale.US,"%02d %02d %02d %02d",g[0],g[1],g[2],g[3])+"\n"+
            "Jogo: "+fgame(g));
    }

    // M5 — Padrão dominante 90%
    public static final class Pattern90 {
        public final int sumLo,sumHi,evenLo,evenHi,lowLo,lowHi,decLo,decHi;
        Pattern90(int a,int b,int c,int d,int e,int f,int g,int h){
            sumLo=a;sumHi=b;evenLo=c;evenHi=d;lowLo=e;lowHi=f;decLo=g;decHi=h;
        }
        public String text(){
            return "Soma "+sumLo+"-"+sumHi+" • pares "+evenLo+"-"+evenHi+
                " • 01-30 "+lowLo+"-"+lowHi+" • décadas "+decLo+"-"+decHi;
        }
    }

    static int pct(int[] a,double p){
        int[] b=a.clone();Arrays.sort(b);
        return b[Math.max(0,Math.min(b.length-1,(int)Math.floor(p*(b.length-1))))];
    }

    public static Pattern90 pattern90(Model m){
        int n=m.draws.size();
        int[] sums=new int[n],ev=new int[n],lo=new int[n],dc=new int[n];
        for(int i=0;i<n;i++){
            int s=0,e=0,l=0;boolean[] seen=new boolean[6];
            for(int x:m.draws.get(i)){s+=x;if(x%2==0)e++;if(x<=30)l++;seen[(x-1)/10]=true;}
            int d=0;for(boolean z:seen)if(z)d++;
            sums[i]=s;ev[i]=e;lo[i]=l;dc[i]=d;
        }
        return new Pattern90(pct(sums,.05),pct(sums,.95),pct(ev,.05),pct(ev,.95),
            pct(lo,.05),pct(lo,.95),pct(dc,.05),pct(dc,.95));
    }

    static boolean in90(int[] g,Pattern90 p){
        int s=0,e=0,l=0;boolean[] seen=new boolean[6];
        for(int x:g){s+=x;if(x%2==0)e++;if(x<=30)l++;seen[(x-1)/10]=true;}
        int d=0;for(boolean z:seen)if(z)d++;
        return s>=p.sumLo&&s<=p.sumHi&&e>=p.evenLo&&e<=p.evenHi&&
               l>=p.lowLo&&l<=p.lowHi&&d>=p.decLo&&d<=p.decHi;
    }

    public static SimpleResult module5Pattern90(Model m){
        Pattern90 p=pattern90(m);
        // Broad but practical sieve: top 36 gives 1,947,792 combinations.
        List<Candidate> top=generateFromPool(m,topNumberPool(m,36),40,true,null);
        Candidate best=null;
        for(Candidate c:top)if(in90(c.game,p)&&!historicExact(m,c.game)){best=c;break;}
        if(best==null)best=top.get(0);
        return new SimpleResult(best,"PADRÃO DOMINANTE (~90% histórico)\n"+p.text()+
            "\nJogo peneirado: "+fgame(best.game)+
            "\nOs 90% descrevem o histórico, não chance futura.");
    }

    // M6 — Pescaria do perímetro de quadra
    public static final class PerimeterStudy {
        public final int mode,median;
        public final double mean;
        public final String report;
        PerimeterStudy(int mode,int median,double mean,String report){
            this.mode=mode;this.median=median;this.mean=mean;this.report=report;
        }
    }

    public static PerimeterStudy perimeterStudy(Model m){
        ArrayList<Integer> v=new ArrayList<>();
        for(Map.Entry<Integer,Integer> e:m.perimeter4to6.entrySet())
            for(int i=0;i<e.getValue();i++)v.add(e.getKey());
        if(v.isEmpty())v.add(60);
        Collections.sort(v);
        int med=v.get(v.size()/2);
        return new PerimeterStudy(m.perimeterMode,med,m.perimeterMean,
            "PERÍMETRO QUADRA → SENA\nMais frequente: "+m.perimeterMode+
            "\nMédia: "+String.format(Locale.US,"%.2f",m.perimeterMean)+
            "\nMediana: "+med);
    }

    public static SimpleResult module6Perimeter(Model m,int[] universe,int window){
        int[] pool=universe==null?topNumberPool(m,36):validatePool(universe,6);
        List<Candidate> top=generateFromPool(m,pool,80,true,null);
        Candidate best=null;
        int tol=Math.max(2,window/10);
        for(Candidate c:top){
            if(c.currentQuadraDistance!=999&&Math.abs(c.currentQuadraDistance-window)<=tol&&!historicExact(m,c.game)){
                best=c;break;
            }
        }
        if(best==null)best=top.get(0);
        return new SimpleResult(best,"PESCARIA DO PERÍMETRO\nJanela: "+window+
            "\nUniverso usado: "+pool.length+" dezenas\nJogo: "+fgame(best.game));
    }

    // M7 — ranking de duques congelado 10 concursos antes + evolução
    static double evolutionPair(Model m,PairStat p,int from){
        double s=0;
        for(int i=from;i<m.draws.size();i++){
            boolean both=contains(m.draws.get(i),p.a)&&contains(m.draws.get(i),p.b);
            s+=both?12:-1;
        }
        return s;
    }

    static List<PairStat> disjointFrozenPairs(Model m,int cut,int max){
        ArrayList<int[]> h=new ArrayList<>();
        for(int i=0;i<cut;i++)h.add(m.draws.get(i));
        Model pm=new Model(h);
        List<PairStat> all=allPairStats(pm);
        ArrayList<PairStat> out=new ArrayList<>();
        for(PairStat p:all){
            boolean clash=false;
            for(PairStat q:out)if(p.a==q.a||p.a==q.b||p.b==q.a||p.b==q.b){clash=true;break;}
            if(!clash)out.add(p);
            if(out.size()>=max)break;
        }
        return out;
    }

    public static SimpleResult module7DuquesEvolution(Model m){
        int cut=Math.max(10,m.draws.size()-10);
        List<PairStat> p=disjointFrozenPairs(m,cut,12);
        p.sort((a,b)->Double.compare(evolutionPair(m,b,cut),evolutionPair(m,a,cut)));
        LinkedHashSet<Integer> s=new LinkedHashSet<>();
        StringBuilder r=new StringBuilder("CORTE: 10 concursos antes\n");
        for(int i=0;i<Math.min(3,p.size());i++){
            PairStat x=p.get(i);s.add(x.a);s.add(x.b);
            r.append(i+1).append("º ").append(fpair(x))
             .append(" • evolução=").append(String.format(Locale.US,"%.1f",evolutionPair(m,x,cut))).append("\n");
        }
        int[] g=setToGame(s);
        Candidate c=cand(m,g,true);
        r.append("Jogo 3 duques: ").append(fgame(g));
        return new SimpleResult(c,r.toString());
    }

    // M8 — Fechamento inteligente evolutivo
    public static final class ClosureResult {
        public final int[] base;
        public final List<Candidate> games;
        public final String report;
        ClosureResult(int[] base,List<Candidate>games,String report){this.base=base;this.games=games;this.report=report;}
    }

    public static ClosureResult module8Closure(Model m,int baseSize,int gameCount){
        baseSize=Math.max(12,Math.min(20,baseSize));
        int[] base=topNumberPool(m,baseSize);
        List<Candidate> pool=generateFromPool(m,base,Math.min(300,(int)Math.max(gameCount*12,50)),true,null);
        ArrayList<Candidate> chosen=new ArrayList<>();
        for(Candidate c:pool){
            boolean near=false;
            for(Candidate x:chosen)if(overlap(c.game,x.game)>=5){near=true;break;}
            if(!near)chosen.add(c);
            if(chosen.size()>=gameCount)break;
        }
        if(chosen.isEmpty()&&!pool.isEmpty())chosen.add(pool.get(0));
        return new ClosureResult(base,chosen,"FECHAMENTO INTELIGENTE EVOLUTIVO\nBase "+baseSize+
            ": "+fgameLong(base)+"\nJogos finais: "+chosen.size()+" • diversidade: máximo 4 dezenas iguais.");
    }

    static String fgameLong(int[] g){
        StringBuilder s=new StringBuilder();
        for(int n:g){if(s.length()>0)s.append(' ');s.append(String.format(Locale.US,"%02d",n));}
        return s.toString();
    }

    // M9 — Quentes x frias x atrasadas
    public static SimpleResult module9HotCold(Model m){
        ArrayList<Integer> hot=new ArrayList<>(),cold=new ArrayList<>(),late=new ArrayList<>();
        for(int n=1;n<=60;n++){hot.add(n);cold.add(n);late.add(n);}
        hot.sort((a,b)->Integer.compare(m.freqRecent[b],m.freqRecent[a]));
        cold.sort((a,b)->Integer.compare(m.freqRecent[a],m.freqRecent[b]));
        late.sort((a,b)->Integer.compare(m.gap[b],m.gap[a]));
        LinkedHashSet<Integer>s=new LinkedHashSet<>();
        for(int i=0;i<2;i++)s.add(hot.get(i));
        for(int i=0;i<2;i++)s.add(cold.get(i));
        for(int i=0;i<late.size()&&s.size()<6;i++)s.add(late.get(i));
        int[] g=setToGame(s);
        Candidate c=cand(m,g,true);
        return new SimpleResult(c,"2 QUENTES + 2 FRIAS + 2 ATRASADAS\nJogo: "+fgame(g));
    }

    // M10 — estruturas evolutivas
    static double groupEvolution(Model m,int[] group,int cut){
        double s=0;
        for(int i=cut;i<m.draws.size();i++){
            int h=overlap(group,m.draws.get(i));
            if(h==group.length)s+=20;
            else if(h==group.length-1)s+=5;
        }
        return s;
    }

    static int[] bestGroup(Model m,int size,int cut){
        int[] pool=topNumberPool(m,22);
        double best=-1e100;int[] out=null;
        if(size==2){
            for(int a=0;a<pool.length-1;a++)for(int b=a+1;b<pool.length;b++){
                int[] g={pool[a],pool[b]};double sc=groupEvolution(m,g,cut)+m.pairAll[Math.min(g[0],g[1])][Math.max(g[0],g[1])];
                if(sc>best){best=sc;out=g;}
            }
        }else if(size==3){
            for(int a=0;a<pool.length-2;a++)for(int b=a+1;b<pool.length-1;b++)for(int c=b+1;c<pool.length;c++){
                int[] g={pool[a],pool[b],pool[c]};double sc=groupEvolution(m,g,cut);
                if(sc>best){best=sc;out=g;}
            }
        }else{
            // derive larger structures from champion candidates, avoiding expensive all-combinations
            List<Candidate> cs=generateFromPool(m,pool,40,true,null);
            for(Candidate c:cs){
                int[] g=Arrays.copyOf(c.game,size);
                double sc=groupEvolution(m,g,cut)+c.score*.05;
                if(sc>best){best=sc;out=g;}
            }
        }
        Arrays.sort(out);return out;
    }

    public static SimpleResult module10Structures(Model m){
        int cut=Math.max(10,m.draws.size()-10);
        int[] pair=bestGroup(m,2,cut),tri=bestGroup(m,3,cut),quad=bestGroup(m,4,cut),quin=bestGroup(m,5,cut);
        LinkedHashSet<Integer>s=new LinkedHashSet<>();
        for(int n:quin)s.add(n);
        for(int n:tri)if(s.size()<6)s.add(n);
        for(int n:pair)if(s.size()<6)s.add(n);
        for(int n:topNumberPool(m,20))if(s.size()<6)s.add(n);
        int[] g=setToGame(s);
        return new SimpleResult(cand(m,g,true),"ESTRUTURAS EVOLUTIVAS\nPar: "+fgameLong(pair)+
            "\nTrio: "+fgameLong(tri)+"\nQuadra: "+fgameLong(quad)+"\nQuina: "+fgameLong(quin)+"\nJogo: "+fgame(g));
    }

    // M11 — mapa estrutural
    public static SimpleResult module11Map(Model m){
        List<Candidate> top=generateFromPool(m,topNumberPool(m,32),50,true,null);
        Candidate best=top.get(0);
        int bestD=-1;
        for(Candidate c:top){
            boolean[] dec=new boolean[6];int maxGap=0;
            for(int i=0;i<6;i++){dec[(c.game[i]-1)/10]=true;if(i>0)maxGap=Math.max(maxGap,c.game[i]-c.game[i-1]);}
            int d=0;for(boolean z:dec)if(z)d++;
            int struct=d*10-maxGap;
            if(struct>bestD){bestD=struct;best=c;}
        }
        return new SimpleResult(best,"MAPA ESTRUTURAL\nQuadrantes/faixas, décadas, vazios e distribuição.\nJogo: "+fgame(best.game));
    }

    // M12 — Super peneira multicritério
    public static SimpleResult module12SuperSieve(Model m){
        Pattern90 p=pattern90(m);
        List<Candidate> cs=generateFromPool(m,topNumberPool(m,36),100,true,null);
        Candidate best=null;double bs=-1e100;
        for(Candidate c:cs){
            int repeat=overlap(c.game,m.draws.get(m.draws.size()-1));
            int consec=0;
            for(int i=1;i<6;i++)if(c.game[i]==c.game[i-1]+1)consec++;
            double s=c.score+(in90(c.game,p)?20:0)+(repeat>=1?3:0)-(consec>2?8:0);
            if(!historicExact(m,c.game)&&s>bs){bs=s;best=c;}
        }
        if(best==null)best=cs.get(0);
        return new SimpleResult(best,"☘ SUPER PENEIRA MULTICRITÉRIO\nPadrão 90% + duques + perímetro + distribuição + repetida.\nJogo: "+fgame(best.game));
    }

    // M13 — quebra-cabeça de duas trincas
    static int tripletTogether(Model m,int a,int b,int c,int end){
        int n=0;for(int i=0;i<end;i++){int[]d=m.draws.get(i);if(contains(d,a)&&contains(d,b)&&contains(d,c))n++;}return n;
    }

    static int[] topTriplet(Model m,int end,Set<Integer> avoid){
        int[] pool=topNumberPool(m,30);int[] best=null;double bs=-1;
        for(int i=0;i<pool.length-2;i++)for(int j=i+1;j<pool.length-1;j++)for(int k=j+1;k<pool.length;k++){
            if(avoid!=null&&(avoid.contains(pool[i])||avoid.contains(pool[j])||avoid.contains(pool[k])))continue;
            int count=tripletTogether(m,pool[i],pool[j],pool[k],end);
            double sc=count*10+numberTrend(m,pool[i])+numberTrend(m,pool[j])+numberTrend(m,pool[k]);
            if(sc>bs){bs=sc;best=new int[]{pool[i],pool[j],pool[k]};}
        }
        return best;
    }

    public static SimpleResult module13TripletPuzzle(Model m){
        int cut=Math.max(10,m.draws.size()-10);
        int[] t1=topTriplet(m,cut,null);
        HashSet<Integer> av=new HashSet<>();for(int n:t1)av.add(n);
        int[] t2=topTriplet(m,cut,av);
        int[] g={t1[0],t1[1],t1[2],t2[0],t2[1],t2[2]};Arrays.sort(g);
        int q=0,qu=0,se=0;
        for(int[] d:m.draws){int h=overlap(g,d);if(h==4)q++;else if(h==5)qu++;else if(h==6)se++;}
        Candidate c=cand(m,g,true);
        return new SimpleResult(c,"☘☘☘ QUEBRA-CABEÇA DE TRINCAS\nTrinca A: "+fgameLong(t1)+
            "\nTrinca B: "+fgameLong(t2)+"\nUnião histórica — quadras: "+q+" • quinas: "+qu+" • senas: "+se+
            "\nPerímetro atual: "+(c.currentQuadraDistance==999?"sem referência":c.currentQuadraDistance)+
            "\nJogo: "+fgame(g));
    }

    // M14 — linha do tempo das duplas
    static double timelineScore(Model m,PairStat p,int from,boolean wantHit){
        double s=0;
        for(int i=from;i<m.draws.size();i++){
            boolean hit=contains(m.draws.get(i),p.a)&&contains(m.draws.get(i),p.b);
            if(wantHit)s+=hit?8:-1; else s+=hit?-2:3;
        }
        return s;
    }

    public static SimpleResult module14PairTimeline(Model m){
        int cut=Math.max(10,m.draws.size()-10);
        ArrayList<int[]> h=new ArrayList<>();for(int i=0;i<cut;i++)h.add(m.draws.get(i));
        List<PairStat> rank=allPairStats(new Model(h));
        PairStat hit=null,fail=null,third=null;
        double bh=-1e100,bf=-1e100,bt=-1e100;
        for(PairStat p:rank){
            double hs=timelineScore(m,p,cut,true),fs=timelineScore(m,p,cut,false);
            if(hs>bh){bh=hs;hit=p;}
            if(fs>bf){bf=fs;fail=p;}
        }
        for(PairStat p:rank){
            if(p==hit||p==fail)continue;
            if((p.a==hit.a||p.a==hit.b||p.b==hit.a||p.b==hit.b))continue;
            double x=p.totalScore+timelineScore(m,p,cut,true);
            if(x>bt){bt=x;third=p;}
        }
        LinkedHashSet<Integer>s=new LinkedHashSet<>();
        s.add(hit.a);s.add(hit.b);s.add(third.a);s.add(third.b);
        // Use best non-failing pair to close six
        for(PairStat p:rank){
            if(p==fail)continue;
            if(!s.contains(p.a)&&!s.contains(p.b)){s.add(p.a);s.add(p.b);break;}
        }
        int[] g=setToGame(s);
        return new SimpleResult(cand(m,g,true),"LINHA DO TEMPO DAS DUPLAS — corte 10\n"+
            "Dupla evoluída para SAIR: "+fpair(hit)+"\nDupla evoluída para FALHAR: "+fpair(fail)+
            "\nDupla de apoio: "+fpair(third)+"\nJogo: "+fgame(g));
    }

    // M15 — quadra convergente + duque evoluído, com pelo menos 1 repetida
    static int pairTogether(Model m,PairStat p){return m.pairAll[p.a][p.b];}

    public static SimpleResult module15ConvergentCore(Model m){
        int cut=Math.max(10,m.draws.size()-10);
        ArrayList<int[]> hist=new ArrayList<>();for(int i=0;i<cut;i++)hist.add(m.draws.get(i));
        Model pm=new Model(hist);
        List<PairStat> rank=allPairStats(pm);

        PairStat a=rank.get(0),b=null;
        double bestConv=-1e100;
        for(PairStat q:rank){
            if(q.a==a.a||q.a==a.b||q.b==a.a||q.b==a.b)continue;
            int both=0;
            for(int[] d:pm.draws)
                if(contains(d,a.a)&&contains(d,a.b)&&contains(d,q.a)&&contains(d,q.b))both++;
            double sc=both*20+q.totalScore;
            if(sc>bestConv){bestConv=sc;b=q;}
        }

        LinkedHashSet<Integer> core=new LinkedHashSet<>();
        core.add(a.a);core.add(a.b);core.add(b.a);core.add(b.b);

        PairStat evo=null;double be=-1e100;
        for(PairStat p:rank){
            if(core.contains(p.a)||core.contains(p.b))continue;
            double sc=evolutionPair(m,p,cut)+p.totalScore*.10;
            if(sc>be){be=sc;evo=p;}
        }

        LinkedHashSet<Integer> s=new LinkedHashSet<>(core);
        s.add(evo.a);s.add(evo.b);
        int[] g=setToGame(s);

        int[] last=m.draws.get(m.draws.size()-1);
        if(overlap(g,last)==0){
            // Preserve quadra; replace one member of evolved pair with strongest repeated number,
            // without duplicating any number already present.
            int rep=-1;double best=-1;
            for(int n:last){
                boolean already=false;
                for(int x:g)if(x==n){already=true;break;}
                double tr=numberTrend(m,n);
                if(!already&&!core.contains(n)&&tr>best){best=tr;rep=n;}
            }
            if(rep>0){
                g[5]=rep;
                Arrays.sort(g);
            }
        }
        Candidate c=cand(m,g,true);
        return new SimpleResult(c,"QUADRA CONVERGENTE + DUQUE EVOLUÍDO\n"+
            "Dupla-mãe: "+fpair(a)+"\nDupla puxada: "+fpair(b)+
            "\nNúcleo de quadra: "+fgameLong(new int[]{a.a,a.b,b.a,b.b})+
            "\nDuque evoluído: "+fpair(evo)+
            "\nRepetidas do último: "+overlap(g,last)+
            "\nJogo final: "+fgame(g));
    }


    public static final class GameClassification {
        public final Candidate candidate;
        public final String report, classification;
        public final double evolution20;
        GameClassification(Candidate c,String r,double e,String cl){candidate=c;report=r;evolution20=e;classification=cl;}
    }

    static int subsetHits16(int[] game,int k,int[] draw){
        int h=overlap(game,draw);
        if(h<k)return 0;
        if(k==1)return h;
        if(k==2)return h*(h-1)/2;
        if(k==3)return h*(h-1)*(h-2)/6;
        if(k==4)return h*(h-1)*(h-2)*(h-3)/24;
        return 0;
    }

    public static GameClassification module16ClassifyGame(Model m,int[] input){
        if(input==null||input.length!=6)throw new IllegalArgumentException("Digite exatamente 6 dezenas.");
        int[] g=input.clone(); Arrays.sort(g);
        boolean[] seen=new boolean[61];
        for(int n:g){if(n<1||n>60||seen[n])throw new IllegalArgumentException("Dezenas inválidas ou repetidas.");seen[n]=true;}

        int start=Math.max(0,m.draws.size()-20), half=Math.max(start,m.draws.size()-10);
        int[] first=new int[5],second=new int[5];
        int d2=0,d3=0,d4=0,d5=0,d6=0;
        StringBuilder line=new StringBuilder();

        for(int i=start;i<m.draws.size();i++){
            int h=overlap(g,m.draws.get(i));
            if(h==2)d2++; else if(h==3)d3++; else if(h==4)d4++; else if(h==5)d5++; else if(h==6)d6++;
            for(int k=1;k<=4;k++){
                int n=subsetHits16(g,k,m.draws.get(i));
                if(i<half)first[k]+=n; else second[k]+=n;
            }
            line.append("C").append(i+1).append(": ").append(h).append(" acertos\n");
        }

        String[] nm={"","Pio (1 dezena)","Duplas","Trincas","Quadras"};
        StringBuilder ev=new StringBuilder();
        double score=0;
        for(int k=1;k<=4;k++){
            int delta=second[k]-first[k];
            double pct=first[k]==0?(second[k]>0?100:0):(delta*100.0/first[k]);
            score+=k*delta;
            ev.append(nm[k]).append(": primeiros 10=").append(first[k])
              .append(" • últimos 10=").append(second[k])
              .append(" • evolução=").append(String.format(Locale.US,"%+.1f%%",pct)).append("\n");
        }

        Candidate c=cand(m,g,true);
        Pattern90 p=pattern90(m);
        boolean standard=in90(g,p);
        score += c.trendScore*.25+c.pairScore*.04+(standard?12:-8);

        String cl=score>=22?"FORTE EVOLUÇÃO HISTÓRICA":
                  score>=7?"EVOLUÇÃO POSITIVA":
                  score>-7?"NEUTRO / ESTÁVEL":"EVOLUÇÃO FRACA NO RECORTE";

        String report="CLASSIFICADOR — ÚLTIMOS 20 CONCURSOS\n"+
            "Jogo: "+fgame(g)+"\nCLASSIFICAÇÃO: "+cl+
            "\nScore evolução: "+String.format(Locale.US,"%.2f",score)+
            "\nJogo dentro do padrão central: "+(standard?"SIM":"NÃO")+
            "\nRepetidas do último: "+overlap(g,m.draws.get(m.draws.size()-1))+
            "\nPadrão histórico: "+p.text()+
            "\n\nEVOLUÇÃO DOS SUBCONJUNTOS\n"+ev+
            "\nACERTOS DO JOGO NO RECORTE\nDuque: "+d2+" • Terno: "+d3+" • Quadra: "+d4+" • Quina: "+d5+" • Sena: "+d6+
            "\n\nLINHA DO TEMPO\n"+line+
            "\nEstudo histórico; não garante resultado futuro.";
        return new GameClassification(c,report,score,cl);
    }

    public static final class QuadrantResult {
        public final Candidate game; public final String report;
        QuadrantResult(Candidate g,String r){game=g;report=r;}
    }
    static final class Pair17 {
        int a,b; double evolution;
        Pair17(int a,int b,double e){this.a=a;this.b=b;this.evolution=e;}
    }
    static boolean contains17(int[] d,int n){return Arrays.binarySearch(d,n)>=0;}
    static int quadrant17(int n){
        int row=(n-1)/10,col=(n-1)%10;
        if(row<3)return col<5?1:2;
        return col<5?3:4;
    }
    static double pairEvolution17(Model m,int a,int b){
        int cut=Math.max(0,m.draws.size()-10);
        int beforeStart=Math.max(0,cut-60),base=0,recent=0;
        for(int i=beforeStart;i<cut;i++)if(contains17(m.draws.get(i),a)&&contains17(m.draws.get(i),b))base++;
        for(int i=cut;i<m.draws.size();i++)if(contains17(m.draws.get(i),a)&&contains17(m.draws.get(i),b))recent++;
        double baseRate=(cut-beforeStart)>0?base*10.0/(cut-beforeStart):0;
        return (recent-baseRate)*12.0+recent*4.0+numberTrend(m,a)+numberTrend(m,b);
    }
    public static QuadrantResult module17QuadrantFishing(Model m){
        ArrayList<Pair17> ps=new ArrayList<>();
        for(int a=1;a<=60;a++)for(int b=a+1;b<=60;b++)ps.add(new Pair17(a,b,pairEvolution17(m,a,b)));
        Collections.sort(ps,(x,y)->Double.compare(y.evolution,x.evolution));

        int limit=Math.min(90,ps.size()); Candidate best=null; Pair17[] chosen=null; double bestScore=-1e99;
        for(int i=0;i<limit;i++){
            Pair17 p1=ps.get(i);
            for(int j=i+1;j<limit;j++){
                Pair17 p2=ps.get(j);
                if(p1.a==p2.a||p1.a==p2.b||p1.b==p2.a||p1.b==p2.b)continue;
                for(int k=j+1;k<limit;k++){
                    Pair17 p3=ps.get(k);
                    int[] g={p1.a,p1.b,p2.a,p2.b,p3.a,p3.b}; Arrays.sort(g);
                    boolean dup=false;for(int x=1;x<6;x++)if(g[x]==g[x-1])dup=true;
                    if(dup)continue;
                    int[] qc=new int[5];for(int n:g)qc[quadrant17(n)]++;
                    if(qc[1]==0||qc[2]==0||qc[3]==0||qc[4]==0)continue;
                    Candidate c=cand(m,g,true);
                    double dist=c.currentQuadraDistance==999?60:c.currentQuadraDistance;
                    double perimeter60=1.0-Math.min(1.0,Math.abs(dist-60)/60.0);
                    double score=p1.evolution+p2.evolution+p3.evolution+c.score*.18+perimeter60*30;
                    if(score>bestScore){bestScore=score;best=c;chosen=new Pair17[]{p1,p2,p3};}
                }
            }
        }
        if(best==null)throw new IllegalStateException("Nenhum jogo encontrado cobrindo os quatro quadrantes.");
        int[] q=new int[5];for(int n:best.game)q[quadrant17(n)]++;
        StringBuilder r=new StringBuilder("MÓDULO 17 — PESCARIA POR EVOLUÇÃO DOS 4 QUADRANTES\n");
        r.append("Ranking-base: até 10 concursos antes • evolução: últimos 10\nReferência do perímetro de quadra: 60 concursos\n\n");
        for(int i=0;i<3;i++)r.append("Dupla ").append(i+1).append(": ")
          .append(String.format(Locale.US,"%02d-%02d",chosen[i].a,chosen[i].b))
          .append(" • Q").append(quadrant17(chosen[i].a)).append("/Q").append(quadrant17(chosen[i].b))
          .append(" • evolução=").append(String.format(Locale.US,"%.2f",chosen[i].evolution)).append("\n");
        r.append("\nDistribuição: Q1=").append(q[1]).append(" Q2=").append(q[2]).append(" Q3=").append(q[3]).append(" Q4=").append(q[4])
         .append("\nDistância atual da quadra: ").append(best.currentQuadraDistance==999?"sem referência":best.currentQuadraDistance+" concursos")
         .append("\nScore final: ").append(String.format(Locale.US,"%.2f",bestScore))
         .append("\nJOGO: ").append(fgame(best.game))
         .append("\n\nEstudo histórico; não garante resultado futuro.");
        return new QuadrantResult(best,r.toString());
    }

    public static final int[] SPINE = {2,5,10,35,40,53};

    public static final class SpineCycle {
        public final int start,end;
        public final int[] pattern;
        public final int[] spineFreq=new int[61];
        public final int[] allFreq=new int[61];
        SpineCycle(int start,int end,int[] pattern){this.start=start;this.end=end;this.pattern=pattern;}
        public int length(){return end-start+1;}
    }

    public static final class SpineStudy {
        public final Candidate game; public final String report; public final double similarity;
        public SpineStudy(Candidate game,String report,double similarity){this.game=game;this.report=report;this.similarity=similarity;}
    }

    static int spineHitCount(int[] draw){int c=0;for(int n:SPINE)if(contains(draw,n))c++;return c;}

    static List<SpineCycle> spineCycles(Model m){
        ArrayList<SpineCycle> out=new ArrayList<>();
        int start=0;HashSet<Integer> seen=new HashSet<>();ArrayList<Integer> patt=new ArrayList<>();
        for(int i=0;i<m.draws.size();i++){
            int[] d=m.draws.get(i);patt.add(spineHitCount(d));
            for(int n:SPINE)if(contains(d,n))seen.add(n);
            if(seen.size()==6){
                int[] p=new int[patt.size()];for(int j=0;j<p.length;j++)p[j]=patt.get(j);
                SpineCycle c=new SpineCycle(start,i,p);
                for(int k=start;k<=i;k++){int[] dr=m.draws.get(k);for(int n:dr)c.allFreq[n]++;for(int n:SPINE)if(contains(dr,n))c.spineFreq[n]++;}
                out.add(c);start=i+1;seen.clear();patt.clear();
            }
        }
        if(start<m.draws.size()){
            int[] p=new int[patt.size()];for(int j=0;j<p.length;j++)p[j]=patt.get(j);
            SpineCycle c=new SpineCycle(start,m.draws.size()-1,p);
            for(int k=start;k<m.draws.size();k++){int[] dr=m.draws.get(k);for(int n:dr)c.allFreq[n]++;for(int n:SPINE)if(contains(dr,n))c.spineFreq[n]++;}
            out.add(c);
        }
        return out;
    }

    static double patternSimilarity(int[] current,int[] hist){
        if(current.length==0||hist.length==0)return 0;
        int len=Math.min(current.length,hist.length);double points=0;
        for(int i=0;i<len;i++){int diff=Math.abs(current[i]-hist[i]);if(diff==0)points+=1;else if(diff==1)points+=.55;else if(diff==2)points+=.15;}
        double positional=points/current.length;
        double lengthPenalty=Math.max(0,1-Math.abs(hist.length-current.length)/(double)Math.max(1,current.length)*.10);
        return Math.max(0,Math.min(1,positional*lengthPenalty));
    }

    static int historicalSpineMode(Model m){
        HashMap<Integer,Integer> h=new HashMap<>();for(int[] d:m.draws){int x=spineHitCount(d);h.put(x,h.getOrDefault(x,0)+1);}int best=0,c=-1;
        for(Map.Entry<Integer,Integer> e:h.entrySet())if(e.getValue()>c){c=e.getValue();best=e.getKey();}return best;
    }

    static double standardSpineScore(Model m,int[] game){
        int diff=Math.abs(overlap(game,SPINE)-historicalSpineMode(m));
        return diff==0?16:diff==1?7:diff==2?-7:-18;
    }

    static double[] cycleNumberScores(Model m){
        List<SpineCycle> cycles=spineCycles(m);double[] score=new double[61];
        if(cycles.size()<2){for(int n=1;n<=60;n++)score[n]=numberTrend(m,n);return score;}
        SpineCycle current=cycles.get(cycles.size()-1);
        for(int i=0;i<cycles.size()-1;i++){
            SpineCycle c=cycles.get(i);double sim=patternSimilarity(current.pattern,c.pattern);
            double w=sim>=.90?2.5+sim*2:sim>=.75?.9+sim:sim*.20;if(w<=0)continue;
            for(int n=1;n<=60;n++)score[n]+=c.allFreq[n]*w*.55;
            int nextIndex=c.start+current.pattern.length;
            if(nextIndex<=c.end&&nextIndex<m.draws.size())for(int n:m.draws.get(nextIndex))score[n]+=w*12;
            for(int n:SPINE)score[n]+=c.spineFreq[n]*w*2.2;
        }
        for(int n=1;n<=60;n++)score[n]+=numberTrend(m,n)*.42;
        return score;
    }

    static String patternText(int[] p){StringBuilder s=new StringBuilder();for(int i=0;i<p.length;i++){if(i>0)s.append('-');s.append(p[i]);}return s.toString();}

    public static SpineStudy module18SpineCycles(Model m,Progress progress){
        if(progress!=null)progress.onProgress("Módulo 18: separando ciclos da espinha dorsal...");
        List<SpineCycle> cycles=spineCycles(m);if(cycles.size()<2)throw new IllegalStateException("Histórico insuficiente para comparar ciclos.");
        SpineCycle current=cycles.get(cycles.size()-1);double[] ns=cycleNumberScores(m);
        ArrayList<Integer> nums=new ArrayList<>();for(int n=1;n<=60;n++)nums.add(n);nums.sort((a,b)->Double.compare(ns[b],ns[a]));
        int[] pool=new int[24];for(int i=0;i<24;i++)pool[i]=nums.get(i);Arrays.sort(pool);
        double[][] pair=pairScoreMatrix(m);Candidate best=null;double bestScore=-1e100;long total=combCount(24,6),done=0;
        for(int a=0;a<19;a++)for(int b=a+1;b<20;b++)for(int c=b+1;c<21;c++)for(int d=c+1;d<22;d++)for(int e=d+1;e<23;e++)for(int f=e+1;f<24;f++){
            int[] g={pool[a],pool[b],pool[c],pool[d],pool[e],pool[f]};Candidate base=score(m,g,pair,true);double cyc=0;for(int x:g)cyc+=ns[x];cyc/=6;
            double fin=base.score+cyc*.65+standardSpineScore(m,g);
            if(fin>bestScore&&!historicExact(m,g)){bestScore=fin;best=new Candidate(g,fin,base.perimeterScore,base.pairScore,base.trendScore,base.patternScore,base.patternHits,base.currentQuadraDistance);}
            done++;if(progress!=null&&done%10000==0)progress.onProgress("Módulo 18: "+done+" / "+total+" jogos");
        }
        if(best==null)throw new IllegalStateException("Não foi possível fechar o jogo da espinha.");
        ArrayList<Integer> ids=new ArrayList<>();for(int i=0;i<cycles.size()-1;i++)ids.add(i);ids.sort((x,y)->Double.compare(patternSimilarity(current.pattern,cycles.get(y).pattern),patternSimilarity(current.pattern,cycles.get(x).pattern)));
        double bestSim=ids.isEmpty()?0:patternSimilarity(current.pattern,cycles.get(ids.get(0)).pattern);
        StringBuilder r=new StringBuilder("MÓDULO 18 — ESPINHA DORSAL • CICLOS • DESENHO RECORRENTE\n");
        r.append("Espinha: 02 05 10 35 40 53\nRegra do ciclo: termina quando as 6 dezenas apareceram ao menos uma vez.\n\nCICLO ATUAL\nConcursos: ").append(current.length()).append("\nDesenho: ").append(patternText(current.pattern)).append("\nEspessura padrão (moda): ").append(historicalSpineMode(m)).append("\n\nCICLOS MAIS PARECIDOS\n");
        for(int i=0;i<Math.min(8,ids.size());i++){SpineCycle c=cycles.get(ids.get(i));double sim=patternSimilarity(current.pattern,c.pattern);r.append(i+1).append("º ciclo ").append(ids.get(i)+1).append(" • ").append(String.format(Locale.US,"%.1f%%",sim*100)).append(" • ").append(patternText(c.pattern)).append("\n");}
        r.append("\nDEZENAS CAMPEÃS NO DESENHO\n");for(int i=0;i<10;i++){int x=nums.get(i);r.append(i+1).append("º ").append(String.format(Locale.US,"%02d",x)).append(" • score=").append(String.format(Locale.US,"%.2f",ns[x])).append("\n");}
        r.append("\nJOGO SUGERIDO: ").append(fgame(best.game)).append("\nSimilaridade melhor ciclo: ").append(String.format(Locale.US,"%.1f%%",bestSim*100)).append("\nEspinha no jogo: ").append(overlap(best.game,SPINE)).append(" dezena(s)\nO motor exige desenho + fase + dezenas recorrentes.\nEstudo histórico; não garante resultado futuro.");
        return new SpineStudy(best,r.toString(),bestSim);
    }

    public static final class Group15Result {public final int[] group15;public final Candidate game;public final String report;Group15Result(int[] g,Candidate c,String r){group15=g;game=c;report=r;}}

    static Candidate bestFrom15(Model m,int[] group15,Progress progress,String label){
        int[] p=validatePool(group15,15);if(p.length!=15)throw new IllegalArgumentException("O grupo precisa ter exatamente 15 dezenas.");
        double[] cyc=cycleNumberScores(m);double[][] pair=pairScoreMatrix(m);Candidate best=null;double bestScore=-1e100;long done=0;
        for(int a=0;a<10;a++)for(int b=a+1;b<11;b++)for(int c=b+1;c<12;c++)for(int d=c+1;d<13;d++)for(int e=d+1;e<14;e++)for(int f=e+1;f<15;f++){
            int[] g={p[a],p[b],p[c],p[d],p[e],p[f]};Candidate base=score(m,g,pair,true);double cs=0;for(int x:g)cs+=cyc[x];cs/=6;double fin=base.score+cs*.72+standardSpineScore(m,g);
            if(fin>bestScore&&!historicExact(m,g)){bestScore=fin;best=new Candidate(g,fin,base.perimeterScore,base.pairScore,base.trendScore,base.patternScore,base.patternHits,base.currentQuadraDistance);}
            done++;if(progress!=null&&done%500==0)progress.onProgress(label+": "+done+" / 5005 combinações");
        }
        if(best==null)throw new IllegalStateException("Nenhum jogo válido encontrado.");return best;
    }

    public static Group15Result module19UserGroup15(Model m,int[] group15,Progress progress){
        int[] group=validatePool(group15,15);Candidate best=bestFrom15(m,group,progress,"Módulo 19");List<SpineCycle> cycles=spineCycles(m);SpineCycle cur=cycles.get(cycles.size()-1);
        String report="MÓDULO 19 — MEU GRUPO DE 15 • 5.005 COMBINAÇÕES\nGrupo salvo: "+fgameLong(group)+"\nCiclo atual: "+cur.length()+" concursos • desenho "+patternText(cur.pattern)+"\nEspinha padrão: 02 05 10 35 40 53\nEspinha no jogo: "+overlap(best.game,SPINE)+" dezena(s)\nJogo campeão das 5.005: "+fgame(best.game)+"\nScore: "+String.format(Locale.US,"%.2f",best.score)+"\nClassificação: ciclo + desenho + recorrência + padrões + duplas + perímetro.\nEstudo histórico; não garante resultado futuro.";
        return new Group15Result(group,best,report);
    }

    static double group15Quality(Model m,Collection<Integer> group,double[] cyc){
        ArrayList<Integer> a=new ArrayList<>(group);double s=0;for(int n:a)s+=cyc[n]*.55+numberTrend(m,n)*.35;
        for(int i=0;i<a.size();i++)for(int j=i+1;j<a.size();j++){int x=Math.min(a.get(i),a.get(j)),y=Math.max(a.get(i),a.get(j));s+=m.pairRecent[x][y]*.12+m.pairAll[x][y]*.015;}
        int[] dec=new int[6];for(int n:a)dec[(n-1)/10]++;for(int x:dec)if(x==0)s-=15;else if(x>5)s-=(x-5)*5;return s;
    }

    static int[] championGroup15(Model m,Progress progress){
        double[] cyc=cycleNumberScores(m);ArrayList<Integer> rank=new ArrayList<>();for(int n=1;n<=60;n++)rank.add(n);rank.sort((a,b)->Double.compare(cyc[b]*.65+numberTrend(m,b)*.35,cyc[a]*.65+numberTrend(m,a)*.35));
        TreeSet<Integer> chosen=new TreeSet<>();for(int i=0;i<15;i++)chosen.add(rank.get(i));double best=group15Quality(m,chosen,cyc);
        for(int round=0;round<5;round++){
            if(progress!=null)progress.onProgress("Módulo 20: refinando grupo de 15 — rodada "+(round+1)+" / 5");int bo=-1,bi=-1;double rb=best;ArrayList<Integer> in=new ArrayList<>(chosen),out=new ArrayList<>();for(int n=1;n<=60;n++)if(!chosen.contains(n))out.add(n);
            for(int rem:in)for(int add:out){TreeSet<Integer> t=new TreeSet<>(chosen);t.remove(rem);t.add(add);double q=group15Quality(m,t,cyc);if(q>rb+.0001){rb=q;bo=rem;bi=add;}}
            if(bo<0)break;chosen.remove(bo);chosen.add(bi);best=rb;
        }
        int[] g=new int[15];int k=0;for(int n:chosen)g[k++]=n;return g;
    }

    public static Group15Result module20Universe15(Model m,Progress progress){
        if(progress!=null)progress.onProgress("Módulo 20: peneirando 60 dezenas para grupo campeão de 15...");int[] group=championGroup15(m,progress);Candidate best=bestFrom15(m,group,progress,"Módulo 20");List<SpineCycle> cycles=spineCycles(m);SpineCycle cur=cycles.get(cycles.size()-1);
        String report="MÓDULO 20 — GRUPO CAMPEÃO DE 15 DO UNIVERSO\nGrupo campeão: "+fgameLong(group)+"\nMétodo: peneira inteligente das 60 + refinamento; não enumera C(60,15).\nDepois testa as 5.005 combinações de 6.\nCiclo atual: "+cur.length()+" concursos • desenho "+patternText(cur.pattern)+"\nEspinha padrão: 02 05 10 35 40 53\nEspinha no jogo: "+overlap(best.game,SPINE)+" dezena(s)\nJogo campeão: "+fgame(best.game)+"\nScore: "+String.format(Locale.US,"%.2f",best.score)+"\nEstudo histórico; não garante resultado futuro.";
        return new Group15Result(group,best,report);
    }


    // ================= STANDALONE — GRUPO CAMPEÃO HISTÓRICO DE 20 =================

    public static final class Group20ChampionResult {
        public final int[] group20;
        public final long sena, quina, quadra, terno;
        public final long sumHits;
        public final double score;
        public final String report;

        Group20ChampionResult(int[] group20,long sena,long quina,long quadra,long terno,
                              long sumHits,double score,String report){
            this.group20=group20;this.sena=sena;this.quina=quina;this.quadra=quadra;
            this.terno=terno;this.sumHits=sumHits;this.score=score;this.report=report;
        }
    }

    static final class Eval20 {
        long sena,quina,quadra,terno,sumHits;
        double score;
    }

    static Eval20 evalGroup20(Model m, Collection<Integer> group){
        HashSet<Integer> s=new HashSet<>(group);
        Eval20 e=new Eval20();

        for(int[] d:m.draws){
            int h=0;
            for(int n:d)if(s.contains(n))h++;
            e.sumHits+=h;
            if(h==6)e.sena++;
            else if(h==5)e.quina++;
            else if(h==4)e.quadra++;
            else if(h==3)e.terno++;
        }

        // Prioridade lexicográfica aproximada: Sena > Quina > Quadra > Terno > acertos.
        e.score = e.sena*1000000000.0
                + e.quina*1000000.0
                + e.quadra*10000.0
                + e.terno*100.0
                + e.sumHits;
        return e;
    }

    static double seed20Score(Model m,int n){
        double s=m.freqAll[n]*2.0 + m.freqRecent[n]*5.0 + numberTrend(m,n)*0.7;
        for(int j=1;j<=60;j++){
            if(j==n)continue;
            int a=Math.min(n,j),b=Math.max(n,j);
            s += m.pairAll[a][b]*0.018 + m.pairRecent[a][b]*0.08;
        }
        return s;
    }

    static int[] greedyGroup20(Model m,int seed,Progress progress,int seedIndex,int seedTotal){
        LinkedHashSet<Integer> chosen=new LinkedHashSet<>();
        chosen.add(seed);

        while(chosen.size()<20){
            int bestN=-1;
            double best=-1e100;

            for(int n=1;n<=60;n++){
                if(chosen.contains(n))continue;
                LinkedHashSet<Integer> trial=new LinkedHashSet<>(chosen);
                trial.add(n);

                // Enquanto ainda é parcial, mede cobertura dos resultados e vínculos internos.
                double sc=0;
                for(int[] d:m.draws){
                    int h=0;
                    for(int x:d)if(trial.contains(x))h++;
                    sc += h*h;
                }
                for(int x:chosen){
                    int a=Math.min(x,n),b=Math.max(x,n);
                    sc += m.pairAll[a][b]*2.5 + m.pairRecent[a][b]*7.0;
                }
                sc += seed20Score(m,n)*0.35;

                if(sc>best){best=sc;bestN=n;}
            }

            if(bestN<0)break;
            chosen.add(bestN);

            if(progress!=null)
                progress.onProgress("Semente "+seedIndex+"/"+seedTotal+
                        " — construindo grupo: "+chosen.size()+"/20");
        }

        int[] out=new int[chosen.size()];
        int k=0;for(int n:chosen)out[k++]=n;
        Arrays.sort(out);
        return out;
    }

    static int[] refineGroup20(Model m,int[] start,Progress progress,String label){
        TreeSet<Integer> chosen=new TreeSet<>();
        for(int n:start)chosen.add(n);

        Eval20 best=evalGroup20(m,chosen);

        for(int round=1;round<=8;round++){
            if(progress!=null)
                progress.onProgress(label+" — refinamento "+round+"/8 • Sena "+
                        best.sena+" • Quina "+best.quina+" • Quadra "+best.quadra);

            int bestOut=-1,bestIn=-1;
            Eval20 roundBest=best;

            ArrayList<Integer> inside=new ArrayList<>(chosen);
            ArrayList<Integer> outside=new ArrayList<>();
            for(int n=1;n<=60;n++)if(!chosen.contains(n))outside.add(n);

            for(int rem:inside){
                for(int add:outside){
                    TreeSet<Integer> trial=new TreeSet<>(chosen);
                    trial.remove(rem);trial.add(add);
                    Eval20 ev=evalGroup20(m,trial);
                    if(ev.score>roundBest.score){
                        roundBest=ev;bestOut=rem;bestIn=add;
                    }
                }
            }

            if(bestOut<0)break;
            chosen.remove(bestOut);chosen.add(bestIn);
            best=roundBest;
        }

        int[] out=new int[20];
        int k=0;for(int n:chosen)out[k++]=n;
        return out;
    }

    public static Group20ChampionResult standaloneChampion20(Model m,Progress progress){
        if(m==null||m.draws.size()<30)
            throw new IllegalStateException("Carregue um histórico válido da Mega-Sena.");

        if(progress!=null)
            progress.onProgress("Mapeando dezenas, duplas e resultados históricos...");

        ArrayList<Integer> seeds=new ArrayList<>();
        for(int n=1;n<=60;n++)seeds.add(n);
        seeds.sort((a,b)->Double.compare(seed20Score(m,b),seed20Score(m,a)));

        // Várias sementes: evita depender de uma única construção gulosa.
        int seedTotal=18;
        int[] champion=null;
        Eval20 championEval=null;

        for(int i=0;i<seedTotal;i++){
            int seed=seeds.get(i);
            int[] g=greedyGroup20(m,seed,progress,i+1,seedTotal);
            g=refineGroup20(m,g,progress,"Semente "+(i+1)+"/"+seedTotal);
            ArrayList<Integer> gc=new ArrayList<>();
            for(int n:g)gc.add(n);
            Eval20 ev=evalGroup20(m,gc);

            if(championEval==null||ev.score>championEval.score){
                championEval=ev;champion=g;
            }
        }

        // Refinamento final do melhor encontrado.
        champion=refineGroup20(m,champion,progress,"CAMPEÃO FINAL");
        ArrayList<Integer> finalList=new ArrayList<>();
        for(int n:champion)finalList.add(n);
        championEval=evalGroup20(m,finalList);

        StringBuilder r=new StringBuilder();
        r.append("GRUPO CAMPEÃO HISTÓRICO DE 20 — MEGA-SENA\n\n")
         .append("Concursos analisados: ").append(m.draws.size()).append("\n")
         .append("Grupo campeão: ").append(fgameLong(champion)).append("\n\n")
         .append("BACKTEST DO GRUPO DE 20\n")
         .append("Sena (6 dentro do grupo): ").append(championEval.sena).append("\n")
         .append("Quina (5 dentro do grupo): ").append(championEval.quina).append("\n")
         .append("Quadra (4 dentro do grupo): ").append(championEval.quadra).append("\n")
         .append("Terno (3 dentro do grupo): ").append(championEval.terno).append("\n")
         .append("Soma total de dezenas cobertas: ").append(championEval.sumHits).append("\n\n")
         .append("MÉTODO\n")
         .append("O motor não tenta enumerar C(60,20). Ele constrói grupos a partir de várias sementes, ")
         .append("mede cobertura histórica, vínculos de duplas, frequência/evolução e depois faz trocas ")
         .append("20 x 40, mantendo somente as trocas que melhoram o backtest.\n\n")
         .append("Critério de classificação: Sena > Quina > Quadra > Terno > cobertura total.\n")
         .append("Resultado histórico/estatístico; não garante premiação futura.");

        return new Group20ChampionResult(
                champion,championEval.sena,championEval.quina,championEval.quadra,
                championEval.terno,championEval.sumHits,championEval.score,r.toString()
        );
    }

}
