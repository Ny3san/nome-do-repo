#pragma once
// Profile picture: a local image decoded with Windows Imaging Component into a GL texture.
#include <windows.h>
#include <wincodec.h>
#include <GL/gl.h>
#include <string>
#include <vector>

struct Avatar {
    GLuint tex=0;
    int w=0,h=0;
    void release() {
        if(tex) glDeleteTextures(1,&tex);
        tex=0; w=h=0;
    }
};

// Decodes the first frame as 32-bit RGBA. Images above 1024 px on a side are refused.
inline bool decodeImage(const std::wstring& file,std::vector<unsigned char>& px,int& w,int& h) {
    CoInitializeEx(nullptr,COINIT_APARTMENTTHREADED);   // S_FALSE/RPC_E_CHANGED_MODE are fine
    IWICImagingFactory* factory=nullptr;
    if(FAILED(CoCreateInstance(CLSID_WICImagingFactory,nullptr,CLSCTX_INPROC_SERVER,IID_PPV_ARGS(&factory)))) return false;
    IWICBitmapDecoder* dec=nullptr;
    IWICBitmapFrameDecode* frame=nullptr;
    IWICFormatConverter* conv=nullptr;
    bool ok=false;
    UINT uw=0,uh=0;
    if(SUCCEEDED(factory->CreateDecoderFromFilename(file.c_str(),nullptr,GENERIC_READ,WICDecodeMetadataCacheOnLoad,&dec)) &&
       SUCCEEDED(dec->GetFrame(0,&frame)) && SUCCEEDED(frame->GetSize(&uw,&uh)) &&
       uw>0 && uh>0 && uw<=1024 && uh<=1024 &&
       SUCCEEDED(factory->CreateFormatConverter(&conv)) &&
       SUCCEEDED(conv->Initialize(frame,GUID_WICPixelFormat32bppRGBA,WICBitmapDitherTypeNone,nullptr,0,WICBitmapPaletteTypeCustom))) {
        w=(int)uw; h=(int)uh;
        px.assign((size_t)w*h*4,0);
        ok=SUCCEEDED(conv->CopyPixels(nullptr,(UINT)w*4,(UINT)px.size(),px.data()));
    }
    if(conv) conv->Release();
    if(frame) frame->Release();
    if(dec) dec->Release();
    factory->Release();
    return ok;
}

// Replaces the texture. Keeps the previous one if decoding fails.
inline bool loadAvatar(const std::wstring& file,Avatar& out) {
    std::vector<unsigned char> px;
    int w=0,h=0;
    if(!decodeImage(file,px,w,h)) return false;
    GLint prev=0, align=0, rowLen=0, skip=0;
    glGetIntegerv(GL_TEXTURE_BINDING_2D,&prev);
    glGetIntegerv(GL_UNPACK_ALIGNMENT,&align);
    glGetIntegerv(GL_UNPACK_ROW_LENGTH,&rowLen);
    glGetIntegerv(GL_UNPACK_SKIP_PIXELS,&skip);
    GLuint tex=0;
    glGenTextures(1,&tex);
    glBindTexture(GL_TEXTURE_2D,tex);
    glPixelStorei(GL_UNPACK_ALIGNMENT,1);
    glPixelStorei(GL_UNPACK_ROW_LENGTH,0);
    glPixelStorei(GL_UNPACK_SKIP_PIXELS,0);
    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
    glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA,w,h,0,GL_RGBA,GL_UNSIGNED_BYTE,px.data());
    glPixelStorei(GL_UNPACK_ALIGNMENT,align);
    glPixelStorei(GL_UNPACK_ROW_LENGTH,rowLen);
    glPixelStorei(GL_UNPACK_SKIP_PIXELS,skip);
    glBindTexture(GL_TEXTURE_2D,(GLuint)prev);
    out.release();
    out.tex=tex;
    out.w=w; out.h=h;
    return true;
}
