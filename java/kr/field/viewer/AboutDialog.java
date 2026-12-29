// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import java.io.*;
import java.util.Properties;
import static kr.field.viewer.Main.*;

/** No sensitive contact data. All notices and the privacy policy work offline. */
final class AboutDialog {
    static final String EMAIL="imdae5813@gmail.com";
    static final String REPO="https://github.com/Nojui/BaroCad";
    final Main a;
    final Properties release=new Properties();
    AboutDialog(Main host){
        a=host;
        try(InputStream in=a.getAssets().open("release.properties")){release.load(in);}catch(Exception ignored){}
    }
    String commit(){String key=release.getProperty("commit","");return key.matches("[0-9a-f]{40}")?key:"";}
    void show(){
        new AlertDialog.Builder(a).setTitle("바로도면  2.1.0"+(commit().isEmpty()?"  ·  시험판":""))
            .setItems(new String[]{"빠른 사용법","오픈소스 라이선스","소스코드  ·  GitHub","개인정보 처리방침","개발자 이준호에게 문의\n"+EMAIL},(d,i)->{
                if(i==0)a.license("Guide.txt");
                if(i==1)licenses();
                if(i==2)source();
                if(i==3)a.license("Privacy.txt");
                if(i==4)link("mailto:"+EMAIL);
            }).setNegativeButton("닫기",null).show();
    }
    void link(String url){
        try{a.startActivity(new Intent(url.startsWith("mailto:")?Intent.ACTION_SENDTO:Intent.ACTION_VIEW,Uri.parse(url)));}
        catch(Exception ex){a.toast("연결할 앱이 없어요.");}
    }
    void licenses(){
        new AlertDialog.Builder(a).setTitle("오픈소스 라이선스")
            .setItems(new String[]{"바로도면 · 이준호 © 2026\nGNU GPL v3 이상 · 무보증","GNU LibreDWG 0.15\n© Free Software Foundation, Inc. 및 기여자 · GNU GPL v3 이상","나눔고딕 · NHN Corporation © 2010\nSIL Open Font License 1.1","재배포와 소스코드 안내"},(d,i)->{
                if(i==3)source();else a.license(i==2?"OFL.txt":"GPL.txt");
            }).setPositiveButton("닫기",null).show();
    }
    void source(){
        String rev=commit();
        AlertDialog.Builder msg=new AlertDialog.Builder(a).setTitle("바로도면 소스코드")
            .setNegativeButton("닫기",null);
        String text="GNU GPL v3 이상에 따라 사용·수정·재배포할 수 있습니다. 별도의 보증은 없습니다.\n\n";
        if(rev.isEmpty())msg.setMessage(text+"시험판과 같이 제공된 BaroCad-2.1.0-source.zip을 이용하세요. 공개 예정 경로는 아래와 같습니다.\n\n"+REPO);
        else msg.setMessage(text+REPO+"\n\n이 버전의 커밋\n"+rev+"\n\n소스와 빌드 스크립트를 무료로 받을 수 있습니다.")
            .setPositiveButton("소스 ZIP",(d,i)->link(REPO+"/archive/"+rev+".zip"))
            .setNeutralButton("GitHub",(d,i)->link(REPO+"/tree/"+rev));
        msg.show();
    }
}
