// SPDX-License-Identifier: GPL-3.0-or-later
package kr.field.viewer;
import android.app.Service;
import android.content.*;
import android.os.*;
import java.io.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Native reader runs in a separate isolated process with two disposable descriptors. */
public final class Decoder extends Service {
    private static native int convert(int src,int dst);
    private Messenger receiver;
    @Override public IBinder onBind(Intent i){
        receiver=new Messenger(new Handler(Looper.getMainLooper(), msg->{
            Bundle data=msg.getData();
            final Messenger remote=msg.replyTo;
            new Thread(null,()->{
                int ret=-9;
                try(ParcelFileDescriptor in=data.getParcelable("i");ParcelFileDescriptor out=data.getParcelable("o")){
                    System.loadLibrary("readcad");ret=convert(in.getFd(),out.getFd());
                }catch(Throwable ignored){}
                try{remote.send(Message.obtain(null,1,ret,0));}catch(Exception ignored){}
            },"ReadDWG",8*1024*1024).start();
            return true;
        }));
        return receiver.getBinder();
    }
    static int decode(Context app,File from,File to)throws Exception{
        final CountDownLatch signal=new CountDownLatch(1);
        final AtomicInteger result=new AtomicInteger(-10);
        final Messenger replies=new Messenger(new Handler(Looper.getMainLooper(),msg->{
            result.set(msg.arg1);signal.countDown();return true;
        }));
        ServiceConnection con=new ServiceConnection(){
            public void onServiceConnected(ComponentName n,IBinder binder){
                try(ParcelFileDescriptor in=ParcelFileDescriptor.open(from,ParcelFileDescriptor.MODE_READ_ONLY);
                    ParcelFileDescriptor out=ParcelFileDescriptor.open(to,ParcelFileDescriptor.MODE_WRITE_ONLY|ParcelFileDescriptor.MODE_TRUNCATE)){
                    Message msg=Message.obtain(null,1);
                    Bundle data=new Bundle();data.putParcelable("i",in);data.putParcelable("o",out);
                    msg.setData(data);msg.replyTo=replies;
                    new Messenger(binder).send(msg);
                }catch(Exception e){signal.countDown();}
            }
            public void onServiceDisconnected(ComponentName name){signal.countDown();}
            public void onBindingDied(ComponentName name){signal.countDown();}
            public void onNullBinding(ComponentName name){signal.countDown();}
        };
        if(!app.bindService(new Intent(app,Decoder.class),con,Context.BIND_AUTO_CREATE))throw new IOException("DWG 읽기 기능을 시작할 수 없어요.");
        try{
            if(!signal.await(100,TimeUnit.SECONDS))throw new IOException("도면을 여는 데 시간이 너무 오래 걸려요. 파일을 확인해 주세요.");
            if(result.get()==-9)throw new IOException("이 기기에서 DWG 엔진을 실행하지 못했어요.");
            if(result.get()<0||to.length()==0)throw new IOException("DWG를 읽지 못했어요. 파일 버전과 손상 여부를 확인해 주세요.");
            return result.get();
        }finally{app.unbindService(con);}
    }
}
