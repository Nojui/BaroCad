// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.io.*;
import static kr.field.viewer.Main.*;

/** Read-only external references and user-selected PDF output. */
final class Exchange {
    final Main a;
    Export pending;
    Sources.Link chosen;
    Exchange(Main app){a=app;}
    private ListAdapter pathRows(String[] labels){
        return new ArrayAdapter<String>(a,android.R.layout.simple_list_item_1,labels){
            @Override public View getView(int i,View recycled,ViewGroup group){
                TextView row=(TextView)super.getView(i,recycled,group);
                row.setSingleLine(false);row.setEllipsize(null);row.setMaxLines(Integer.MAX_VALUE);
                row.setTextSize(15);a.pad(row,20,13);row.setTextColor(INK);
                row.setLayoutParams(new AbsListView.LayoutParams(M,W));
                return row;
            }
        };
    }
    private AlertDialog folderPrompt;
    void dismissFolderPrompt(){
        if(folderPrompt!=null){folderPrompt.dismiss();folderPrompt=null;}
    }
    void offerFolder(){
        Sources.Sheet opened=a.sheet;
        if(opened==null||!opened.needsFolder||opened.folderPromptShown||a.isFinishing()||a.isDestroyed())return;
        dismissFolderPrompt();
        opened.folderPromptShown=true;
        AlertDialog dialog=new AlertDialog.Builder(a)
            .setTitle(opened.doc.items.isEmpty()?"도면이 비어 보일 수 있어요":"도면 일부가 안 보일 수 있어요")
            .setMessage("이 도면은 다른 도면 파일(외부참조)도 함께 사용해요.\n\n"
                +"도면 파일들이 들어 있는 폴더를 한 번 등록하면 하위 폴더까지 자동으로 찾아서 함께 보여 줘요.")
            .setPositiveButton("폴더 등록",(d,i)->{if(a.sheet==opened&&a.board!=null)a.shelf.pick();})
            .setNegativeButton("그냥 열기",null).create();
        folderPrompt=dialog;
        dialog.setOnDismissListener(d->{if(folderPrompt==dialog)folderPrompt=null;});
        dialog.show();
    }
    void links(){
        Sources.Sheet sheet=a.sheet;if(sheet==null)return;
        if(sheet.links.isEmpty()){a.toast("이 모형에 외부참조가 없어요.");return;}
        String[] labels=new String[sheet.links.size()];
        for(int i=0;i<labels.length;i++){
            Sources.Link link=sheet.links.get(i);
            labels[i]=(link.ok?"✓  ":"!   ")+link.title+"   ·   "+Sources.leaf(link.expected)+"\n"+link.detail;
        }
        new AlertDialog.Builder(a).setTitle("외부참조  "+labels.length).setAdapter(pathRows(labels),(d,k)->{
            Sources.Link link=sheet.links.get(k);
            AlertDialog.Builder option=new AlertDialog.Builder(a).setTitle(link.title)
                .setNegativeButton("취소",null).setPositiveButton("파일 지정",(v,i)->{
                    chosen=link;
                    Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
                    pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                    try{a.startActivityForResult(pick,ATTACH);}catch(Exception ex){a.toast("파일 선택기를 열 수 없어요.");}
                });
            if(link.choices.isEmpty()){
                option.setMessage((link.ok?"현재 연결\n":"연결 상태\n")+link.detail+
                    "\n\n도면에 저장된 경로 (확인용)\n"+link.expected+
                    "\n\n파일을 지정하면 이 도면을 다시 열어요. 원본 파일은 바뀌지 않아요.");
            }else{
                String[] paths=new String[link.choices.size()];
                for(int j=0;j<paths.length;j++)paths[j]=link.choiceRoot+link.choices.get(j).path;
                option.setTitle("연결할 파일 선택 · "+link.title)
                    .setAdapter(pathRows(paths),(q,j)->{
                        if(a.sheet==sheet){chosen=link;attach(link.choices.get(j).uri);}
                    });
            }
            if(a.getSharedPreferences("refs",0).contains(link.key))option.setNeutralButton("자동 찾기 복원",(q,w)->{
                SharedPreferences pref=a.getSharedPreferences("refs",0);String old=pref.getString(link.key,null);
                pref.edit().remove(link.key).apply();a.shelf.releaseIfUnused(old);a.reload();
            });
            option.show();
        }).setPositiveButton("닫기",null).setNeutralButton("참조 폴더 선택",(d,i)->a.shelf.pick())
          .setNegativeButton("다시 읽기",(d,i)->a.reload()).show();
    }
    void attach(Uri file){
        if(chosen==null||a.sheet==null)return;
        if(!"content".equals(file.getScheme())||Sources.identity(file).equals(Sources.identity(a.sheet.uri))){
            a.toast("원본과 다른 참조 파일을 선택하세요.");return;
        }
        a.shelf.keep(file);
        SharedPreferences pref=a.getSharedPreferences("refs",0);String old=pref.getString(chosen.key,null);
        pref.edit().putString(chosen.key,file.toString()).apply();a.shelf.releaseIfUnused(old);chosen=null;a.reload();
    }
    void pdf(){
        if(a.board.empty()){a.toast("보이는 도면이 없어요.");return;}
        LinearLayout box=a.col();a.pad(box,21,6);
        RadioGroup area=group("전체 도면","현재 화면");
        RadioGroup paper=group("A3","A4");
        CheckBox include=new CheckBox(a);include.setText("저장한 측정과 손글씨 포함");include.setTextColor(INK);
        include.setChecked(a.board.notes.visible&&!a.board.notes.saved.isEmpty());
        include.setEnabled(!a.board.notes.saved.isEmpty());
        box.addView(area,a.lp(M,51));box.addView(paper,a.lp(M,51));box.addView(include,a.lp(M,54));
        boolean warning=a.board.doc.selected!=null||a.sheet!=null&&a.sheet.incomplete()||a.board.doc.warning!=0||!a.board.doc.omissions.isEmpty();
        box.addView(a.txt("불러온 레이어 중 켜진 것만 흰 배경에 저장해요. 외부참조 밝기는 원래 농도로 출력해요. 용지에 맞춰 크기가 바뀌므로 출력 축척은 고정되지 않아요. PDF 글꼴은 나눔고딕으로 통일해요."+
                (warning?"\n일부 객체나 참조가 누락될 수 있어요.":""),13,warning?AMBER:SUB,false),a.lp(M,W));
        new AlertDialog.Builder(a).setTitle("PDF 내보내기").setView(box).setNegativeButton("취소",null)
            .setPositiveButton("저장 위치",(d,w)->{
                pending=new Export(a.board,a.face,((RadioButton)area.getChildAt(0)).isChecked(),include.isChecked(),((RadioButton)paper.getChildAt(0)).isChecked());
                String name=a.filename.replaceAll("(?i)\\.(dwg|dxf)$","").replace('/','_')+".pdf";
                Intent create=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/pdf").putExtra(Intent.EXTRA_TITLE,name);
                try{a.startActivityForResult(create,PDF);}catch(Exception ex){pending=null;a.toast("저장 위치를 선택할 수 없어요.");}
            }).show();
    }
    RadioGroup group(String first,String second){
        RadioGroup g=new RadioGroup(a);g.setOrientation(LinearLayout.HORIZONTAL);
        for(String s:new String[]{first,second}){
            RadioButton b=new RadioButton(a);b.setId(View.generateViewId());b.setText(s);b.setTextSize(15);b.setTextColor(INK);g.addView(b,new RadioGroup.LayoutParams(0,a.dp(48),1));
        }
        g.check(g.getChildAt(0).getId());return g;
    }
    void write(Uri output){
        Export data=pending;pending=null;
        if(data==null||a.sheet==null||data.doc!=a.board.doc){a.toast("도면을 다시 열어 내보내 주세요.");return;}
        if(!"content".equals(output.getScheme())||Sources.identity(output).equals(Sources.identity(a.sheet.uri))){
            a.toast("다른 PDF 파일을 선택하세요.");return;
        }
        AlertDialog wait=new AlertDialog.Builder(a).setTitle("PDF 저장 중").setView(new ProgressBar(a)).setCancelable(false).show();
        a.worker.submit(()->{
            File tmp=null;boolean success=false;
            try{
                String name=a.display(output);
                if(Sources.cadName(name))throw new IOException("도면 보호");
                tmp=File.createTempFile("baro-",".pdf",a.getCacheDir());
                try(BufferedOutputStream out=new BufferedOutputStream(new FileOutputStream(tmp))){data.write(out);}
                if(tmp.length()<100)throw new IOException();
                try(InputStream in=new FileInputStream(tmp);OutputStream out=a.getContentResolver().openOutputStream(output,"w")){
                    if(out==null)throw new IOException();byte[] buf=new byte[65536];int n;
                    while((n=in.read(buf))!=-1)out.write(buf,0,n);
                    out.flush();
                }
                success=true;
            }catch(Exception|OutOfMemoryError ignored){}
            finally{if(tmp!=null)tmp.delete();}
            final String message=success?"PDF를 저장했어요.":"PDF를 저장하지 못했어요. 저장 공간과 위치를 확인하세요.";
            a.runOnUiThread(()->{if(!a.isDestroyed()){wait.dismiss();a.toast(message);}});
        });
    }
}
