import importlib.util, unittest, datetime as dt
from pathlib import Path
from unittest.mock import patch
from urllib.parse import urlparse, parse_qs
spec=importlib.util.spec_from_file_location('accounts',Path(__file__).resolve().parents[1]/'sincronizar-cuentas.py')
a=importlib.util.module_from_spec(spec);spec.loader.exec_module(a)
class Tests(unittest.TestCase):
    def test_youtube(self):
        def api(url, token=None, data=None):
            p=urlparse(url);q=parse_qs(p.query)
            if p.path.endswith('/subscriptions'):
                self.assertEqual(q['mine'],['true']);return {'items':[{'snippet':{'resourceId':{'channelId':'UC1'}}}]}
            if p.path.endswith('/channels'):return {'items':[{'contentDetails':{'relatedPlaylists':{'uploads':'UU1'}}}]}
            return {'items':[{'snippet':{'title':'Real','videoOwnerChannelTitle':'Canal'},'contentDetails':{'videoId':'abcdefghijk','videoPublishedAt':'2026-12-10T12:00:00Z'}},{'snippet':{'title':'Private video'},'contentDetails':{'videoId':'01234567890','videoPublishedAt':'2026-12-10T12:00:00Z'}}]}
        with patch.object(a,'api',api):
            items,status=a.google_feed('test');self.assertEqual(len(items),1);self.assertEqual(items[0]['url'],'https://www.youtube.com/watch?v=abcdefghijk')
    def test_spotify(self):
        date=dt.date.today().isoformat()
        def api(url,token=None,data=None):
            if '/me/following?' in url:return {'artists':{'items':[{'id':'abc','name':'Artist'}]}}
            return {'items':[{'id':'album1','name':'New','release_date':date,'release_date_precision':'day','artists':[{'name':'Artist'}]},{'id':'old','name':'Old','release_date':'2000-01-01','release_date_precision':'day'}]}
        with patch.object(a,'api',api):
            items,status=a.spotify_feed('test');self.assertEqual(len(items),1);self.assertEqual(items[0]['title'],'New')
    def test_delivery(self):
        with patch.object(a,'adb_path',return_value='adb'),patch.object(a.subprocess,'run') as r:
            a.deliver('youtube',[{'id':'x','date':'2026-12-10'},{'id':'x','date':'2026-12-09'},{'id':'y','date':'2026-12-11'}],'ok','test:5555')
            import json
            payload=json.loads(r.call_args.kwargs['input']);self.assertEqual([x['id'] for x in payload['items']],['y','x']);self.assertNotIn('token',payload)
if __name__=='__main__':unittest.main()
