import os
from pypdf import PdfReader

dir_path = r"c:\Users\veera\Desktop\aerosaga_project\temporal.io-drone-mission-control\docs\aerosaga_doc"
for fname in os.listdir(dir_path):
    if fname.endswith('.pdf'):
        fpath = os.path.join(dir_path, fname)
        try:
            reader = PdfReader(fpath)
            text_pages = []
            for i, page in enumerate(reader.pages):
                txt = page.extract_text()
                if txt:
                    text_pages.append(f"--- Page {i+1} ---\n{txt}")
            full_txt = '\n'.join(text_pages)
            out_path = os.path.join(dir_path, fname + ".txt")
            with open(out_path, 'w', encoding='utf-8') as f:
                f.write(full_txt)
            print(f"Extracted {fname}: {len(reader.pages)} pages, {len(full_txt)} chars")
        except Exception as e:
            print(f"Error {fname}: {e}")
