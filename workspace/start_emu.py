import subprocess, time, sys
p = subprocess.Popen([r"H:\Android\Sdk\emulator\emulator.exe", "-avd", "Pixel_6a",
                      "-gpu", "swiftshader_indirect", "-no-audio", "-partition-size", "512", "-no-window"],
                     stdout=open(r"C:\Users\melch\AppData\Local\Temp\emu6a2.log","wb"), stderr=subprocess.STDOUT)
print("emulator pid", p.pid)
time.sleep(120)
import subprocess as sp
out = sp.run(["adb","devices"],capture_output=True,text=True).stdout
print("adb devices:", out.strip()[-300:])
