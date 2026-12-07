import { useEffect, useId, useRef, useState } from 'react';

export default function TableScroll({ label, pinFirst = false, children }) {
  const id = useId();
  const wrapper = useRef(null);
  const [scroll, setScroll] = useState({ overflow: false, more: false });

  useEffect(() => {
    const region = wrapper.current;
    const update = () => {
      const remaining = region.scrollWidth - region.clientWidth;
      const overflow = remaining > 1;
      const more = overflow && remaining - region.scrollLeft > 1;
      setScroll(current => current.overflow === overflow && current.more === more ? current : { overflow, more });
    };
    const observer = new ResizeObserver(update);
    observer.observe(region);
    observer.observe(region.firstElementChild);
    region.addEventListener('scroll', update, { passive: true });
    update();
    return () => { observer.disconnect(); region.removeEventListener('scroll', update); };
  }, []);

  return <>
    {scroll.overflow && <div className="table-scroll-control">
      {scroll.more && <button className="link-btn link-btn--quiet" aria-controls={id} onClick={() => {
        const region = wrapper.current;
        region.scrollLeft += region.clientWidth / 2;
        region.focus({ preventScroll: true });
      }}>Scroll for more <span aria-hidden="true">→</span></button>}
    </div>}
    <div id={id} ref={wrapper} className={`table-wrap${pinFirst ? ' pin-first-column' : ''}${scroll.overflow ? ' is-scrollable' : ''}`}
      tabIndex={scroll.overflow ? 0 : undefined} role="region" aria-label={label}>
      {children}
    </div>
  </>;
}
