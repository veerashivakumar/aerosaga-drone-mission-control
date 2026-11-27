import re
import zlib
import os

def extract_pdf_simple(pdf_path):
    with open(pdf_path, 'rb') as f:
        content = f.read()
    
    # Extract streams
    stream_re = re.compile(rb'stream[\r\n]+(.*?)[\r\n]+endstream', re.DOTALL)
    text_chunks = []
    
    for match in stream_re.finditer(content):
        stream_data = match.group(1)
        # Try decompressing
        try:
            decompressed = zlib.decompress(stream_data)
        except Exception:
            decompressed = stream_data
        
        # Look for text in BT ... ET blocks or string literals ( ... ) Tj / TJ
        # Simple extraction of strings in parentheses before Tj or in TJ arrays
        tj_matches = re.findall(rb'\((.*?)\)\s*Tj', decompressed)
        for tj in tj_matches:
            try:
                text_chunks.append(tj.decode('latin1'))
            except:
                pass
        
        # TJ array matching: [ (str1) num (str2) ... ] TJ
        array_matches = re.findall(rb'\[(.*?)\]\s*TJ', decompressed, re.DOTALL)
        for arr in array_matches:
            strs = re.findall(rb'\((.*?)\)', arr)
            text_chunks.append(''.join([s.decode('latin1', errors='ignore') for s in strs]))

    res = ' '.join(text_chunks)
    # clean up escape characters
    res = res.replace('\\n', '\n').replace('\\r', '\n').replace('\\t', ' ')
    res = re.sub(r'\\([0-7]{3})', lambda m: chr(int(m.group(1), 8)), res)
    res = res.replace('\\(', '(').replace('\\)', ')')
    return res

dir_path = r"c:\Users\veera\Desktop\aerosaga_project\temporal.io-drone-mission-control\docs\aerosaga_doc"
for fname in os.listdir(dir_path):
    if fname.endswith('.pdf'):
        txt = extract_pdf_simple(os.path.join(dir_path, fname))
        out_path = os.path.join(dir_path, fname + ".txt")
        with open(out_path, 'w', encoding='utf-8') as f:
            f.write(txt)
        print(f"Extracted PDF {fname} -> {len(txt)} chars")
