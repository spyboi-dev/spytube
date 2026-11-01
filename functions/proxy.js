export async function onRequest(context) {
  const { request } = context;
  const url = new URL(request.url).searchParams.get('url');
  
  if (!url) return new Response('Missing url', { status: 400 });

  let response = await fetch(url, {
    headers: {
      'User-Agent': request.headers.get('user-agent') || 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36',
      'Referer': new URL(url).origin
    }
  });

  let html = await response.text();
  
  // Inject our popup blocker (like uBlock Origin)
  const script = `<script>
    // 1. Block window.open
    window.open = function(url) { 
      console.log('SPYTube: Blocked popup to ' + url); 
      return { closed: false, focus: function(){}, close: function(){} }; 
    };
    
    // 2. Block top-level redirects
    Object.defineProperty(window, 'onbeforeunload', {
      value: function(e) { return "Blocked"; },
      writable: false
    });
    
    // 3. Intercept target=_blank links
    document.addEventListener('click', function(e) {
      let a = e.target.closest('a');
      if (a && (a.target === '_blank' || a.href.includes('interlinecustom'))) {
        console.log('SPYTube: Blocked link click to', a.href);
        e.preventDefault();
        e.stopPropagation();
      }
    }, true);
  </script>`;
  
  // Also inject a base tag so assets load from the original domain
  const origin = new URL(url).origin;
  html = html.replace('<head>', `<head><base href="${origin}/">\n${script}`);

  // Create a new response so we can modify the headers
  return new Response(html, {
    status: response.status,
    headers: {
      'Content-Type': 'text/html;charset=UTF-8',
      'Access-Control-Allow-Origin': '*'
    }
  });
}
