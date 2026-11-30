/**
 * SPYTube PWA — 404 page
 */
export function renderNotFound(container) {
  container.classList.add('not-found-page');
  container.innerHTML = `
    <div class="not-found-box">
      <div class="not-found-code">404</div>
      <div class="not-found-title">Page not found</div>
      <div class="not-found-text">That page doesn't exist or was moved.</div>
      <a class="not-found-btn" href="/">Go to Home</a>
    </div>
  `;
}
