package com.k2fsa.sherpa.onnx;

/** Compile-time stub; real implementation lives in prebuilt/classes2.dex. */
public class OnlineRecognizer {
    public OnlineRecognizer(android.content.res.AssetManager assets, OnlineRecognizerConfig config) { }
    public OnlineStream createStream(String hotwords) { return null; }
    public boolean isReady(OnlineStream stream) { return false; }
    public void decode(OnlineStream stream) { }
    public OnlineRecognizerResult getResult(OnlineStream stream) { return null; }
    public boolean isEndpoint(OnlineStream stream) { return false; }
    public void reset(OnlineStream stream) { }
    public void release() { }
}
