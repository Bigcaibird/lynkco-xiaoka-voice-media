package com.cardesk.mediaprobe;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;
import android.widget.TextView;

import java.util.concurrent.atomic.AtomicInteger;

public class MainActivity extends Activity {
    private static final String TAG = "MediaProbe";
    private static final String SVC_PKG = "ecarx.xsf.mediacenter";
    private static final String SVC_CLS = "ecarx.xsf.mediacenter.MediaCenterService";
    private static final String ACTION_SVC = "ecarx.xsf.MEDIA_CENTER_SERVICE";
    private static final String ACTION_INTERNAL = "ecarx.xsf.MEDIA_CENTER_INTERNAL_API_SERVICE";
    private static final String DESC_SVC = "ecarx.xsf.mediacenter.IMediaCenterSvc";
    private static final String DESC_INTERNAL = "ecarx.xsf.mediacenter.IMediaCenterInternalApiSvc";
    private static final String DESC_OBS = "ecarx.xsf.mediacenter.vr.IMusicIntentObserver";

    private TextView tv;
    private volatile IBinder binderSvc;
    private volatile IBinder binderInternal;
    private boolean noDeclare = false;
    private String op = "all";
    private int ctrlCmd = 0;
    private int playMode = 0;
    private boolean collectZ = true;
    private final AtomicInteger obsK = new AtomicInteger();
    private final AtomicInteger obsN = new AtomicInteger();
    private final AtomicInteger obsL = new AtomicInteger();

    private final IBinder observer = new Binder() {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            data.enforceInterface(DESC_OBS);
            if (code == 1) {
                obsK.incrementAndGet();
                log("OBS k(search) called");
                reply.writeNoException();
                reply.writeInt(1);
                return true;
            }
            if (code == 2) {
                obsN.incrementAndGet();
                log("OBS n(play) called");
                reply.writeNoException();
                reply.writeInt(1);
                return true;
            }
            if (code == 3) {
                int cmd = data.readInt();
                obsL.incrementAndGet();
                log("OBS l(ctrl) called cmd=" + cmd);
                reply.writeNoException();
                reply.writeInt(1);
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }
    };

    private final ServiceConnection connSvc = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            binderSvc = service;
            log("connected SVC binder=" + service);
            maybeRun();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            binderSvc = null;
            log("disconnected SVC");
        }
    };

    private final ServiceConnection connInternal = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            binderInternal = service;
            log("connected INTERNAL binder=" + service);
            maybeRun();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            binderInternal = null;
            log("disconnected INTERNAL");
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        tv = new TextView(this);
        tv.setText("MediaProbe");
        setContentView(tv);
        log("perm MEDIACENTER=" + checkSelfPermission("ecarx.oem.permission.OPENAPI_MEDIACENTER_PERMISSION"));
        noDeclare = getIntent().getBooleanExtra("noDeclare", false);
        op = getIntent().getStringExtra("op");
        if (op == null) op = "all";
        ctrlCmd = getIntent().getIntExtra("cmd", 0);
        playMode = getIntent().getIntExtra("mode", 0);
        collectZ = getIntent().getBooleanExtra("z", true);
        log("noDeclare=" + noDeclare + " op=" + op + " cmd=" + ctrlCmd + " mode=" + playMode + " z=" + collectZ);

        Intent i1 = new Intent(ACTION_SVC);
        i1.setComponent(new ComponentName(SVC_PKG, SVC_CLS));
        log("bind SVC ok=" + bindService(i1, connSvc, Context.BIND_AUTO_CREATE));

        Intent i2 = new Intent(ACTION_INTERNAL);
        i2.setComponent(new ComponentName(SVC_PKG, SVC_CLS));
        log("bind INTERNAL ok=" + bindService(i2, connInternal, Context.BIND_AUTO_CREATE));
    }

    @Override
    protected void onDestroy() {
        try {
            unbindService(connSvc);
        } catch (Throwable ignored) {
        }
        try {
            unbindService(connInternal);
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }

    private void maybeRun() {
        if (binderSvc == null || binderInternal == null) {
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(800);
                    if (!noDeclare) {
                        declare();
                        Thread.sleep(800);
                    }
                    switch (op) {
                        case "ctrl":
                            ctrl(6, ctrlCmd);
                            break;
                        case "fav":
                            play(6, 1, "");
                            break;
                        case "rec":
                            play(6, 2, "");
                            break;
                        case "artist":
                            play(6, -1, "周杰伦");
                            break;
                        case "song":
                            play(-2, -1, "晴天");
                            break;
                        case "search":
                            search(6, "晴天");
                            break;
                        case "collect":
                            collect(0, collectZ);
                            break;
                        case "play":
                            simpleInt(4, "playCtrlPlay");
                            break;
                        case "pause":
                            simpleInt(5, "playCtrlPause");
                            break;
                        case "stop":
                            simpleInt(6, "playCtrlStop");
                            break;
                        case "forward":
                            simpleInt(7, "playCtrlFastForward");
                            break;
                        case "rewind":
                            simpleInt(8, "playCtrlRewind");
                            break;
                        case "next":
                            simpleInt(9, "playCtrlNext");
                            break;
                        case "prev":
                            simpleInt(10, "playCtrlPrevious");
                            break;
                        case "mode":
                            playType(playMode);
                            break;
                        case "replay":
                            simpleInt(12, "playCtrlReplay");
                            break;
                        case "info":
                            queryInfo();
                            break;
                        case "playmusic":
                            sendRawPlay(6, "播放音乐");
                            break;
                        default:
                            ctrl(6, 0);
                            Thread.sleep(300);
                            play(6, 1, "");
                            Thread.sleep(300);
                            play(6, -1, "周杰伦");
                            Thread.sleep(300);
                            play(-2, -1, "晴天");
                            Thread.sleep(300);
                            search(6, "晴天");
                            break;
                    }
                    Thread.sleep(1500);
                    log("SUMMARY k=" + obsK.get() + " n=" + obsN.get() + " l=" + obsL.get());
                } catch (Throwable t) {
                    log("run ex: " + t);
                }
            }
        }).start();
    }

    private void declare() {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESC_SVC);
            data.writeIntArray(new int[]{-2, 6});
            data.writeStrongBinder(observer);
            boolean t = binderSvc.transact(23, data, reply, 0);
            reply.readException();
            boolean r = reply.readInt() != 0;
            log("declare[-2,6] transacted=" + t + " result=" + r);
        } catch (Throwable t) {
            log("declare ex: " + t);
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private void ctrl(int sourceType, int cmd) {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESC_INTERNAL);
            data.writeInt(sourceType);
            data.writeInt(cmd);
            boolean t = binderInternal.transact(21, data, reply, 0);
            reply.readException();
            boolean r = reply.readInt() != 0;
            log("o0(source=" + sourceType + ",cmd=" + cmd + ") transacted=" + t + " result=" + r);
        } catch (Throwable t) {
            log("o0 ex: " + t);
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private void collect(int type, boolean z) {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESC_INTERNAL);
            data.writeInt(type);
            data.writeInt(z ? 1 : 0);
            boolean t = binderInternal.transact(13, data, reply, 0);
            reply.readException();
            boolean r = reply.readInt() != 0;
            log("collect(type=" + type + ",z=" + z + ") transacted=" + t + " result=" + r);
        } catch (Throwable t) {
            log("collect ex: " + t);
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private void play(int sourceType, int targetPlayType, String keyword) {
        sendDVar(18, "n(play)", sourceType, targetPlayType, keyword);
    }

    private void search(int sourceType, String keyword) {
        sendDVar(15, "k(search)", sourceType, -1, keyword);
    }

    private void simpleInt(int txn, String label) {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESC_INTERNAL);
            boolean t = binderInternal.transact(txn, data, reply, 0);
            reply.readException();
            int r = reply.readInt();
            log(label + "() transacted=" + t + " result=" + r);
        } catch (Throwable t) {
            log(label + " ex: " + t);
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private void playType(int mode) {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESC_INTERNAL);
            data.writeInt(mode);
            boolean t = binderInternal.transact(11, data, reply, 0);
            reply.readException();
            int r = reply.readInt();
            log("playCtrlPlayType(mode=" + mode + ") transacted=" + t + " result=" + r);
        } catch (Throwable t) {
            log("playType ex: " + t);
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private void queryInfo() {
        boolean playing = false;
        Parcel d1 = Parcel.obtain(), r1 = Parcel.obtain();
        try {
            d1.writeInterfaceToken(DESC_INTERNAL);
            binderInternal.transact(1, d1, r1, 0);
            r1.readException();
            playing = r1.readInt() != 0;
        } catch (Throwable t) {
            log("hasPlayingMedia ex: " + t);
        } finally {
            d1.recycle();
            r1.recycle();
        }
        Parcel d2 = Parcel.obtain(), r2 = Parcel.obtain();
        try {
            d2.writeInterfaceToken(DESC_INTERNAL);
            binderInternal.transact(3, d2, r2, 0);
            r2.readException();
            IBinder allInfo = r2.readStrongBinder();
            if (allInfo == null) {
                log("INFO hasPlaying=" + playing + " allInfo=null");
                return;
            }
            int clientType = queryBinderInt(allInfo, "ecarx.xsf.mediacenter.IAllPlaybackInfo", 1);
            IBinder musicInfo = queryBinderBinder(allInfo, "ecarx.xsf.mediacenter.IAllPlaybackInfo", 2);
            if (musicInfo == null) {
                log("INFO hasPlaying=" + playing + " clientType=" + clientType + " musicInfo=null");
                return;
            }
            String desc = "ecarx.xsf.mediacenter.IMusicPlaybackInfo";
            String title = queryBinderString(musicInfo, desc, 2);
            String artist = queryBinderString(musicInfo, desc, 3);
            int status = queryBinderInt(musicInfo, desc, 11);
            int loopMode = queryBinderInt(musicInfo, desc, 18);
            int supCollect = queryBinderInt(musicInfo, desc, 20);
            int collected = queryBinderInt(musicInfo, desc, 21);
            int supLoop = queryBinderInt(musicInfo, desc, 28);
            log("INFO hasPlaying=" + playing + " clientType=" + clientType
                + " title=" + title + " artist=" + artist + " status=" + status
                + " loopMode=" + loopMode + " supCollect=" + supCollect
                + " collected=" + collected + " supLoop=" + supLoop);
        } catch (Throwable t) {
            log("queryInfo ex: " + t);
        } finally {
            d2.recycle();
            r2.recycle();
        }
    }

    private int queryBinderInt(IBinder b, String desc, int txn) throws RemoteException {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(desc);
            b.transact(txn, d, r, 0);
            r.readException();
            return r.readInt();
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    private String queryBinderString(IBinder b, String desc, int txn) throws RemoteException {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(desc);
            b.transact(txn, d, r, 0);
            r.readException();
            return r.readString();
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    private IBinder queryBinderBinder(IBinder b, String desc, int txn) throws RemoteException {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(desc);
            b.transact(txn, d, r, 0);
            r.readException();
            return r.readStrongBinder();
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    private void sendRawPlay(int sourceType, String rawText) {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESC_INTERNAL);
            data.writeInt(1);
            data.writeInt(1);
            data.writeString(rawText);
            data.writeString("");
            data.writeString("");
            data.writeInt(sourceType);
            data.writeString("");
            data.writeString("");
            data.writeString("");
            data.writeString("");
            data.writeString("");
            data.writeString("");
            data.writeString("");
            data.writeString("");
            data.writeInt(-1);
            data.writeString("");
            data.writeString("");
            data.writeInt(-1);
            data.writeString("");
            data.writeString("");
            data.writeString("");
            data.writeInt(1);
            data.writeInt(-1);
            data.writeString("");
            boolean t = binderInternal.transact(18, data, reply, 0);
            reply.readException();
            boolean r = reply.readInt() != 0;
            log("n(playRaw rawText=" + rawText + ") transacted=" + t + " result=" + r);
        } catch (Throwable t) {
            log("sendRawPlay ex: " + t);
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private void sendDVar(int code, String label, int sourceType, int targetPlayType, String keyword) {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESC_INTERNAL);
            data.writeInt(1);
            data.writeInt(1);
            data.writeString("");
            data.writeString("");
            data.writeString("");
            data.writeInt(sourceType);
            data.writeString("");
            data.writeString("");
            data.writeString("");
            data.writeString("");
            data.writeString("");
            data.writeString("");
            data.writeString("");
            data.writeString("");
            data.writeInt(-1);
            data.writeString(keyword);
            data.writeString("");
            data.writeInt(-1);
            data.writeString("");
            data.writeString("");
            data.writeString("");
            data.writeInt(1);
            data.writeInt(targetPlayType);
            data.writeString("");
            boolean t = binderInternal.transact(code, data, reply, 0);
            reply.readException();
            boolean r = reply.readInt() != 0;
            log(label + "(source=" + sourceType + ",w=" + targetPlayType + ",kw=" + keyword + ") transacted=" + t + " result=" + r);
        } catch (Throwable t) {
            log(label + " ex: " + t);
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private void log(final String s) {
        Log.d(TAG, s);
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                tv.append("\n" + s);
            }
        });
    }
}
