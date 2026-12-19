package com.adong.adchat.supermode;
import android.os.ParcelFileDescriptor;

interface ISelectionCapture {
    void destroy() = 16777114;
    ParcelFileDescriptor takeFrame() = 1;
}
