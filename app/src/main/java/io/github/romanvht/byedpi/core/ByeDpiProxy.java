package io.github.romanvht.byedpi.core;

   
                                 
                                                                          
                                                                                   
   
public final class ByeDpiProxy {
    static { System.loadLibrary("byedpi"); }

    private native int jniStartProxy(String[] args);
    private native int jniStopProxy();
    public native int jniForceClose();

                                                                   
    public int startProxy(String[] args) { return jniStartProxy(args); }
    public int stopProxy() { return jniStopProxy(); }
}
