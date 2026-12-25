#!/usr/bin/env python3
"""Provision the authorized CashTracker Firebase client asset before permanent APK signing.
The input google-services file may contain multiple apps. No credentials are logged or committed.
"""
import argparse, json, pathlib, shutil, struct, zipfile

PACKAGE="com.cashtracker.app"
PROJECT="appcore-2026"
APP_ID="1:316863421809:android:606949df6ce237754f2ad0"
SENDER="316863421809"
ASSET="assets/cash-firebase.json"

def build_asset(config):
    info=config["project_info"]
    if info.get("project_id")!=PROJECT or str(info.get("project_number"))!=SENDER:
        raise ValueError("Unexpected Firebase project or sender")
    apps=[i for i in config["client"] if i.get("client_info",{}).get("android_client_info",{}).get("package_name")==PACKAGE]
    if len(apps)!=1 or apps[0]["client_info"]["mobilesdk_app_id"]!=APP_ID:
        raise ValueError("Missing or mismatched CashTracker Android registration")
    keys=[x.get("current_key") for x in apps[0].get("api_key",[]) if x.get("current_key")]
    if not keys:raise ValueError("Firebase client API key is missing")
    return {"package":PACKAGE,"projectId":PROJECT,"applicationId":APP_ID,"senderId":SENDER,
            "apiKey":keys[0],"storageBucket":info.get("storage_bucket","")}

def reject_signed(path):
    # An APK v2/v3 signature block terminates immediately before the ZIP central directory.
    with open(path,'rb') as inp:
        inp.seek(0,2);end=inp.tell();inp.seek(max(0,end-65557));tail=inp.read()
        at=tail.rfind(b"PK\x05\x06")
        if at<0 or at+22>len(tail):raise ValueError("Not an APK ZIP")
        central=struct.unpack_from("<I",tail,at+16)[0]
        if central>=16:
            inp.seek(central-16)
            if inp.read(16)==b"APK Sig Block 42":raise ValueError("Refusing to alter an already-signed APK")
    with zipfile.ZipFile(path) as z:
        for i in z.namelist():
            if i.upper().startswith("META-INF/") and i.upper().endswith((".SF",".RSA",".DSA",".EC")):
                raise ValueError("Refusing to alter a JAR-signed APK")

def layout(path):
    with zipfile.ZipFile(path) as z, open(path,'rb') as f:
        out={}
        for info in z.infolist():
            if info.filename in out:raise ValueError("Duplicate ZIP entry")
            f.seek(info.header_offset);hdr=f.read(30)
            if hdr[:4]!=b"PK\x03\x04":raise ValueError("Invalid local ZIP header")
            n,e=struct.unpack_from("<HH",hdr,26)
            offset=info.header_offset+30+n+e
            if info.compress_type==zipfile.ZIP_STORED and not info.is_dir():
                if offset%4:raise ValueError("Stored ZIP entry is not aligned")
                if info.filename.startswith("lib/") and info.filename.endswith(".so") and offset%16384:
                    raise ValueError("Native library is not 16 KiB aligned")
            out[info.filename]=(info.header_offset,info.CRC,info.file_size,info.compress_size,info.compress_type)
        return out

def provision(unsigned,config,output):
    if unsigned.resolve()==output.resolve() or output.exists():raise ValueError("Choose a fresh output path")
    reject_signed(unsigned)
    asset=build_asset(json.loads(config.read_text()))
    original=layout(unsigned)
    if ASSET in original:raise ValueError("The unsigned APK already contains a Firebase runtime asset")
    with zipfile.ZipFile(unsigned) as z:
        dex=b"".join(z.read(n) for n in z.namelist() if n.startswith("classes") and n.endswith(".dex"))
        if b"Lcom/cashtracker/app/CashApplication;" not in dex or APP_ID.encode() not in dex:
            raise ValueError("APK has no verified CashTracker runtime initialization")
        resources=z.read("resources.arsc")
        if (b"google_app_id" in resources or "google_app_id".encode("utf-16le") in resources) and not (
            APP_ID.encode() in resources or APP_ID.encode("utf-16le") in resources):
            raise ValueError("APK contains a different compiled Firebase app ID")
    try:
        shutil.copyfile(unsigned,output)
        with zipfile.ZipFile(output,"a",compression=zipfile.ZIP_DEFLATED) as z:
            z.writestr(ASSET,json.dumps(asset,separators=(",",":")),compress_type=zipfile.ZIP_DEFLATED)
        after=layout(output)
        if set(after)!=set(original)|{ASSET} or any(original[k]!=after[k] for k in original):
            raise ValueError("Original APK layout changed")
        with zipfile.ZipFile(output) as z:
            if json.loads(z.read(ASSET))!=asset:raise ValueError("Firebase asset verification failed")
        print("Verified CashTracker Firebase runtime configuration and unchanged original APK entry offsets")
    except BaseException:
        output.unlink(missing_ok=True)
        raise

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--unsigned",required=True,type=pathlib.Path)
    p.add_argument("--google-services",required=True,type=pathlib.Path)
    p.add_argument("--output",required=True,type=pathlib.Path)
    args=p.parse_args()
    provision(args.unsigned,args.google_services,args.output)
