import zlib
import re

def inspect_pdf(path):
    with open(path, 'rb') as f:
        content = f.read()
    print("PDF:", path, "size:", len(content))
    # find /Filter
    filters = re.findall(rb'/Filter\s*/?([A-Za-z0-9]+)', content)
    print("Filters:", set(filters))
    
    # Let's see if there are hex strings or other text operators: ' / " / TJ / Tj / Do / etc.
    # Also check /Type /ObjStm
    obj_stms = len(re.findall(rb'/Type\s*/ObjStm', content))
    print("ObjStm count:", obj_stms)
    
    # Try finding any decompressed stream and print snippet
    stream_re = re.compile(rb'stream[\r\n]+(.*?)[\r\n]+endstream', re.DOTALL)
    for i, m in enumerate(stream_re.finditer(content)):
        raw = m.group(1)
        try:
            d = zlib.decompress(raw)
            # check for text operators or ascii
            ascii_text = re.findall(rb'[A-Za-z0-9 ,.?!:;\'"()-]{4,}', d)
            if len(ascii_text) > 5:
                print(f"Stream {i} snippet: {ascii_text[:10]}")
        except Exception:
            pass

inspect_pdf(r"c:\Users\veera\Desktop\aerosaga_project\temporal.io-drone-mission-control\docs\aerosaga_doc\AeroSaga_Team_Integration_Rules-1.pdf")
