from pathlib import Path
import re
import xml.etree.ElementTree as ET
root = Path(__file__).resolve().parents[1] / "app/src/main"
ids = {i.attrib['name'] for p in (root / 'res/values').glob('*.xml') for i in ET.parse(p).getroot().findall('item') if i.attrib.get('type') == 'id'}
activity = (root / 'java/com/hackbravia/home/HomeActivity.kt').read_text(encoding='utf-8')
assert not re.search(r'(?:setTag|getTag)\(\s*android\.R\.', activity)
assert 'keyart_loading' in ids
assert activity.count('R.id.keyart_loading') == 3
print('OK: the three tag operations use the declared app resource; no android.R tag keys')
