import queue, socket, threading, time

def listener():
 s=socket.socket()
 s.bind(('127.0.0.1',0))
 return s
class LocalLink:
 def __init__(self,path,port):
  self.path=path
  self.port=port
  self.front=listener()
  self.front.listen(1)
  self.local=self.front.getsockname()[1]
  self.rtt=0
  self.stopped=False
  self.sockets=[self.front]
  self.spawn(self.accept)
  self.spawn(self.config)
 def spawn(self,fn,*args):
  threading.Thread(target=fn,args=args,daemon=True).start()
 def config(self):
  while not self.stopped:
   try:self.rtt=int((self.path/'rtt').read_text())
   except (ValueError,OSError):pass
   time.sleep(.005)
 def accept(self):
  try:
   a,_=self.front.accept()
   b=socket.create_connection(('127.0.0.1',self.port))
   self.sockets.extend([a,b])
   for x in (a,b):x.setsockopt(socket.IPPROTO_TCP,socket.TCP_NODELAY,1)
   for x,y in [(a,b),(b,a)]:
    q=queue.Queue(256)
    self.spawn(self.read,x,q)
    self.spawn(self.write,y,q)
  except OSError:
   if not self.stopped:raise
 def read(self,s,q):
  try:
   while not self.stopped:
    buf=s.recv(65536)
    if not buf:break
    q.put((time.perf_counter()+self.rtt*.0005,buf))
  except OSError:pass
  finally:q.put(None)
 def write(self,s,q):
  try:
   while not self.stopped:
    item=q.get()
    if item is None:break
    when,buf=item
    wait=when-time.perf_counter()
    if wait>0:time.sleep(wait)
    s.sendall(buf)
   s.shutdown(socket.SHUT_WR)
  except OSError:pass
 def close(self):
  self.stopped=True
  for s in self.sockets:s.close()
