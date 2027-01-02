package com.fongmi.android.tv.utils;

import android.content.Context;
import android.content.pm.PackageManager;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;

import androidx.core.content.ContextCompat;

import com.fongmi.android.tv.App;
import com.github.catvod.Proxy;
import com.github.catvod.crawler.SpiderDebug;

public class NsdDeviceDiscovery {

    private static final String SERVICE_TYPE = "_webhtv._tcp.";
    private static final String PERMISSION_ACCESS_LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK";

    private static NsdManager.RegistrationListener registration;

    private final Listener listener;
    private NsdManager.DiscoveryListener discovery;
    private WifiManager.MulticastLock lock;

    public NsdDeviceDiscovery(Listener listener) {
        this.listener = listener;
    }

    public static synchronized void register() {
        if (registration != null || Proxy.getPort() <= 0) return;
        NsdManager manager = getManager();
        if (manager == null || !hasLocalNetworkPermission()) {
            SpiderDebug.log("nsd", "skip register: missing local network permission or NsdManager");
            return;
        }
        NsdServiceInfo service = new NsdServiceInfo();
        service.setServiceName("WebHTV-" + Util.getDeviceName());
        service.setServiceType(SERVICE_TYPE);
        service.setPort(Proxy.getPort());
        registration = new NsdManager.RegistrationListener() {
            @Override
            public void onServiceRegistered(NsdServiceInfo serviceInfo) {
            }

            @Override
            public void onRegistrationFailed(NsdServiceInfo serviceInfo, int errorCode) {
                registration = null;
            }

            @Override
            public void onServiceUnregistered(NsdServiceInfo serviceInfo) {
                registration = null;
            }

            @Override
            public void onUnregistrationFailed(NsdServiceInfo serviceInfo, int errorCode) {
            }
        };
        try {
            manager.registerService(service, NsdManager.PROTOCOL_DNS_SD, registration);
        } catch (SecurityException | IllegalArgumentException e) {
            registration = null;
            SpiderDebug.log("nsd", "registerService failed: %s", e.getMessage());
        }
    }

    public void start() {
        stop();
        NsdManager manager = getManager();
        if (manager == null || !hasLocalNetworkPermission()) {
            SpiderDebug.log("nsd", "skip discover: missing local network permission or NsdManager");
            return;
        }
        acquireLock();
        discovery = new NsdManager.DiscoveryListener() {
            @Override
            public void onDiscoveryStarted(String serviceType) {
            }

            @Override
            public void onServiceFound(NsdServiceInfo serviceInfo) {
                if (SERVICE_TYPE.equals(serviceInfo.getServiceType())) resolve(serviceInfo);
            }

            @Override
            public void onServiceLost(NsdServiceInfo serviceInfo) {
            }

            @Override
            public void onDiscoveryStopped(String serviceType) {
            }

            @Override
            public void onStartDiscoveryFailed(String serviceType, int errorCode) {
                stop();
            }

            @Override
            public void onStopDiscoveryFailed(String serviceType, int errorCode) {
            }
        };
        try {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discovery);
        } catch (SecurityException | IllegalArgumentException e) {
            discovery = null;
            releaseLock();
            SpiderDebug.log("nsd", "discoverServices failed: %s", e.getMessage());
        }
    }

    public void stop() {
        if (discovery != null) {
            try {
                NsdManager manager = getManager();
                if (manager != null) manager.stopServiceDiscovery(discovery);
            } catch (Exception ignored) {
            }
            discovery = null;
        }
        releaseLock();
    }

    private void resolve(NsdServiceInfo serviceInfo) {
        NsdManager manager = getManager();
        if (manager == null || !hasLocalNetworkPermission()) return;
        try {
            manager.resolveService(serviceInfo, new NsdManager.ResolveListener() {
                @Override
                public void onResolveFailed(NsdServiceInfo serviceInfo, int errorCode) {
                }

                @Override
                public void onServiceResolved(NsdServiceInfo serviceInfo) {
                    if (serviceInfo.getHost() == null || serviceInfo.getPort() <= 0) return;
                    String url = "http://" + serviceInfo.getHost().getHostAddress() + ":" + serviceInfo.getPort();
                    App.post(() -> listener.onServiceFound(url));
                }
            });
        } catch (SecurityException | IllegalArgumentException e) {
            SpiderDebug.log("nsd", "resolveService failed: %s", e.getMessage());
        }
    }

    private static boolean hasLocalNetworkPermission() {
        Context context = App.get();
        if (context == null) return false;
        try {
            context.getPackageManager().getPermissionInfo(PERMISSION_ACCESS_LOCAL_NETWORK, 0);
        } catch (PackageManager.NameNotFoundException ignored) {
            // 低版本系统未定义 ACCESS_LOCAL_NETWORK 权限时直接放行
            return true;
        }
        return ContextCompat.checkSelfPermission(context, PERMISSION_ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED;
    }

    private void acquireLock() {
        WifiManager manager = (WifiManager) App.get().getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (manager == null) return;
        lock = manager.createMulticastLock("webhtv-nsd");
        lock.setReferenceCounted(false);
        lock.acquire();
    }

    private void releaseLock() {
        if (lock == null) return;
        try {
            if (lock.isHeld()) lock.release();
        } catch (Exception ignored) {
        }
        lock = null;
    }

    private static NsdManager getManager() {
        return (NsdManager) App.get().getSystemService(Context.NSD_SERVICE);
    }

    public interface Listener {

        void onServiceFound(String url);
    }
}
