package com.umitm0d.tvizle

   
                                                                                 
                                                                              
  
                                                                               
                                                                           
                                                                          
                                                                           
                                                                              
                                                                             
                                                                              
                                                                      
                                                                          
                                                                   
   
object NativeGuard {
    init { System.loadLibrary("umitguard") }

                                                                                                                         
    external fun sigOk(localSigHex: String, expectedSigHex: String): Boolean

                                                                              
                                                                          
                                                               
                                                     
    external fun unlockSecret(localSigHex: String, expectedSigHex: String, obfBase64: String, key: Int): String

                                                                           
                                                                      
    external fun antiDebugOk(): Boolean
}
