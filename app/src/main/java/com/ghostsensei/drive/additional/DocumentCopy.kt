package com.ghostsensei.drive.additional

import java.io.InputStream
import java.io.OutputStream

/** Bounded local copying. Callers own only their new destination and handle its cleanup. */
internal object DocumentCopy {
    fun transfer(input:InputStream,output:OutputStream,checkActive:()->Unit={},checkSpace:()->Unit={}) {
        val buffer=ByteArray(65536)
        while(true){
            checkActive()
            val count=input.read(buffer)
            if(count<0)break
            checkSpace();output.write(buffer,0,count)
        }
        checkActive()
    }
}
