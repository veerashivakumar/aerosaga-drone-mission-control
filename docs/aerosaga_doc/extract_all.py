import zipfile
import xml.etree.ElementTree as ET
import os
import sys

def extract_docx(docx_path):
    with zipfile.ZipFile(docx_path, 'r') as z:
        xml_content = z.read('word/document.xml')
        tree = ET.fromstring(xml_content)
        texts = []
        for elem in tree.iter():
            if elem.tag.endswith('}t'):
                if elem.text:
                    texts.append(elem.text)
            elif elem.tag.endswith('}p'):
                texts.append('\n')
            elif elem.tag.endswith('}tr'):
                texts.append('\n')
            elif elem.tag.endswith('}tc'):
                texts.append(' | ')
        full_text = ''.join(texts)
        lines = [l.strip() for l in full_text.split('\n')]
        return '\n'.join([l for l in lines if l])

dir_path = os.path.dirname(os.path.abspath(__file__))
for fname in os.listdir(dir_path):
    if fname.endswith('.docx'):
        fpath = os.path.join(dir_path, fname)
        text = extract_docx(fpath)
        out_path = os.path.join(dir_path, fname + ".txt")
        with open(out_path, 'w', encoding='utf-8') as f:
            f.write(text)
        print(f"Extracted {fname} -> {len(text)} chars")
