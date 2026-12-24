"""A tiny web server that can continue a download halfway (Python's own can't)."""
import os, re, sys
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer


class Handler(SimpleHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'

    def send_head(self):
        path = self.translate_path(self.path)
        m = re.match(r'bytes=(\d+)-(\d*)$', self.headers.get('Range', ''))
        if not m or not os.path.isfile(path):
            return super().send_head()
        size = os.path.getsize(path)
        start, end = int(m[1]), min(int(m[2] or size - 1), size - 1)
        if start >= size:
            self.send_error(416)
            return None
        f = open(path, 'rb')
        f.seek(start)
        self.send_response(206)
        self.send_header('Content-Type', self.guess_type(path))
        self.send_header('Content-Range', f'bytes {start}-{end}/{size}')
        self.send_header('Content-Length', str(end - start + 1))
        self.end_headers()
        self.left = end - start + 1
        return f

    def copyfile(self, source, out):
        left = getattr(self, 'left', None)
        self.left = None
        while left is None or left > 0:
            data = source.read(65536 if left is None else min(65536, left))
            if not data:
                break
            out.write(data)
            if left is not None:
                left -= len(data)


ThreadingHTTPServer(('', int(sys.argv[1])), Handler).serve_forever()
