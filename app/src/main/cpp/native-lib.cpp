                                         
  
                                                                            
                                                                           
                                                                      
                                                                     
                                                                        
                                                                           
                                                                    
                                                                             
                                                                            
  
                                                                          
                                                        

#include <jni.h>
#include <string>
#include <cstring>
#include <cstdint>

#include <cstdio>
#include <cstdlib>

namespace {

                                                                        
                                                                              
const int8_t* base64Table() {
    static int8_t t[256];
    static bool init = false;
    if (!init) {
        for (auto& v : t) v = -1;
        const char* alphabet =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        for (int i = 0; i < 64; i++) t[(unsigned char)alphabet[i]] = (int8_t)i;
        init = true;
    }
    return t;
}

std::string base64Decode(const std::string& in) {
    const int8_t* T = base64Table();
    std::string out;
    out.reserve(in.size() * 3 / 4 + 3);
    int val = 0, bits = -8;
    for (unsigned char c : in) {
        if (c == '=' || T[c] == -1) continue;
        val = (val << 6) + T[c];
        bits += 6;
        if (bits >= 0) {
            out.push_back((char)((val >> bits) & 0xFF));
            bits -= 8;
        }
    }
    return out;
}

                                                             
                                                                          
std::string xorDeobf(const std::string& base64, int key) {
    std::string raw = base64Decode(base64);
    std::string out(raw.size(), '\0');
    for (size_t i = 0; i < raw.size(); i++) {
        out[i] = (char)((unsigned char)raw[i] ^ ((key + (int)i) & 0xFF));
    }
    return out;
}

                                                                            
                                                                            
                                                    
bool constantTimeEq(const std::string& a, const std::string& b) {
    if (a.size() != b.size()) return false;
    unsigned char diff = 0;
    for (size_t i = 0; i < a.size(); i++) diff |= (unsigned char)(a[i] ^ b[i]);
    return diff == 0;
}

                                                                                
                                                                               
                                                                             
                                                                              
                                                                                 
                                                                
bool antiDebugOkCached() {
    static const bool result = [] {
        FILE* f = fopen("/proc/self/status", "r");
        if (!f) return true;
        char line[256];
        bool ok = true;
        while (fgets(line, sizeof line, f)) {
            if (strncmp(line, "TracerPid:", 10) == 0) {
                ok = (atoi(line + 10) == 0);
                break;
            }
        }
        fclose(f);
        return ok;
    }();
    return result;
}

}             

extern "C" {

                                                                            
                                                                            
                                                           
JNIEXPORT jboolean JNICALL
Java_com_umitm0d_tvizle_NativeGuard_sigOk(JNIEnv* env, jobject         ,
                                           jstring localSigHex, jstring expectedSigHex) {
    const char* lc = env->GetStringUTFChars(localSigHex, nullptr);
    const char* ex = env->GetStringUTFChars(expectedSigHex, nullptr);
    bool ok = lc && ex && constantTimeEq(std::string(lc), std::string(ex));
    if (lc) env->ReleaseStringUTFChars(localSigHex, lc);
    if (ex) env->ReleaseStringUTFChars(expectedSigHex, ex);
    return ok ? JNI_TRUE : JNI_FALSE;
}

                                         
                                                                              
                                                                      
                                                          
JNIEXPORT jstring JNICALL
Java_com_umitm0d_tvizle_NativeGuard_unlockSecret(JNIEnv* env, jobject         ,
                                                  jstring localSigHex, jstring expectedSigHex,
                                                  jstring obfBase64, jint key) {
    const char* lc = env->GetStringUTFChars(localSigHex, nullptr);
    const char* ex = env->GetStringUTFChars(expectedSigHex, nullptr);
    bool ok = lc && ex && constantTimeEq(std::string(lc), std::string(ex));
    if (lc) env->ReleaseStringUTFChars(localSigHex, lc);
    if (ex) env->ReleaseStringUTFChars(expectedSigHex, ex);
    if (!ok) return env->NewStringUTF("");

    const char* b64 = env->GetStringUTFChars(obfBase64, nullptr);
    std::string decoded = b64 ? xorDeobf(std::string(b64), (int)key) : std::string();
    if (b64) env->ReleaseStringUTFChars(obfBase64, b64);
    return env->NewStringUTF(decoded.c_str());
}

                                                                      
                                                                           
JNIEXPORT jboolean JNICALL
Java_com_umitm0d_tvizle_NativeGuard_antiDebugOk(JNIEnv*        , jobject         ) {
    return antiDebugOkCached() ? JNI_TRUE : JNI_FALSE;
}

}              
