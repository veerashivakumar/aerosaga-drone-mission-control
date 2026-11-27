with open(r"c:\Users\veera\Desktop\aerosaga_project\temporal.io-drone-mission-control\docs\aerosaga_doc\AeroSaga_Team_Integration_Rules-1.pdf", 'rb') as f:
    data = f.read()

import re
print("Matches:")
for m in re.finditer(rb'BT(.*?)ET', data, re.DOTALL):
    bt = m.group(1)
    print(bt[:200])
    print("---")
if not re.search(rb'BT(.*?)ET', data, re.DOTALL):
    print("No BT...ET. Showing first 1000 bytes:")
    print(data[:1000])
