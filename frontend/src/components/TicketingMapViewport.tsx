import { useEffect, useRef, useState, type PointerEvent, type ReactNode } from 'react';
import { Maximize2, Minus, Plus } from 'lucide-react';

type View = { x: number; y: number; scale: number };
type Size = { width: number; height: number };

const maxScale = 3;
const control = 'grid size-8 cursor-pointer place-items-center rounded-md border border-stone-300 bg-white text-stone-800 hover:bg-stone-100';

export function TicketingMapViewport({ width, height, children }: Size & { children: ReactNode }) {
  const viewport = useRef<HTMLDivElement>(null);
  const [size, setSize] = useState<Size>({ width: 0, height: 0 });
  const [view, setView] = useState<View>({ x: 0, y: 0, scale: 1 });
  const [dragging, setDragging] = useState(false);
  const pointer = useRef<{ id: number; x: number; y: number; moved: boolean } | null>(null);
  const suppressClick = useRef(false);
  // [T-06] 휠은 페이지 스크롤에 양보한다. Ctrl(⌘)+휠·트랙패드 핀치만 확대·축소하고, 그냥 휠을 굴리면 방법을 잠깐 알려 준다
  const [wheelHint, setWheelHint] = useState(false);
  const wheelHintTimer = useRef<number | undefined>(undefined);
  useEffect(() => () => window.clearTimeout(wheelHintTimer.current), []);

  const fitScale = Math.min(1, size.width / width, size.height / height) || 1;
  const minScale = Math.min(0.3, fitScale);

  function contain(next: View) {
    const offset = (position: number, space: number) =>
      space >= 0 ? space / 2 : Math.min(0, Math.max(space, position));
    return {
      ...next,
      x: offset(next.x, size.width - width * next.scale),
      y: offset(next.y, size.height - height * next.scale),
    };
  }

  function fit() {
    setView(contain({ x: 0, y: 0, scale: fitScale }));
  }

  function zoom(factor: number, x = size.width / 2, y = size.height / 2) {
    setView(previous => {
      const scale = Math.min(maxScale, Math.max(minScale, previous.scale * factor));
      const ratio = scale / previous.scale;
      return contain({ x: x - (x - previous.x) * ratio, y: y - (y - previous.y) * ratio, scale });
    });
  }

  function pan(x: number, y: number) {
    setView(previous => contain({ ...previous, x: previous.x + x, y: previous.y + y }));
  }

  useEffect(() => {
    const node = viewport.current;
    if (!node) return;
    const updateSize = () => setSize({ width: node.clientWidth, height: node.clientHeight });
    updateSize();
    const observer = new ResizeObserver(updateSize);
    observer.observe(node);
    return () => observer.disconnect();
  }, []);

  useEffect(() => {
    if (size.width > 0 && size.height > 0) fit();
  }, [size.width, size.height, width, height]);

  useEffect(() => {
    const node = viewport.current;
    if (!node) return;
    const onWheel = (event: WheelEvent) => {
      if (event.deltaY === 0) return;
      if (!event.ctrlKey && !event.metaKey) {
        setWheelHint(true);
        window.clearTimeout(wheelHintTimer.current);
        wheelHintTimer.current = window.setTimeout(() => setWheelHint(false), 1500);
        return;
      }
      event.preventDefault();
      const rect = node.getBoundingClientRect();
      const delta = event.deltaY * (event.deltaMode === 1 ? 16 : event.deltaMode === 2 ? size.height : 1);
      zoom(Math.exp(-Math.max(-120, Math.min(120, delta)) * 0.003), event.clientX - rect.left, event.clientY - rect.top);
    };
    node.addEventListener('wheel', onWheel, { passive: false });
    return () => node.removeEventListener('wheel', onWheel);
  }, [size.width, size.height, width, height]);

  function move(event: PointerEvent<HTMLDivElement>) {
    const start = pointer.current;
    if (!start || start.id !== event.pointerId) return;
    const dx = event.clientX - start.x;
    const dy = event.clientY - start.y;
    if (!start.moved) {
      if (Math.hypot(dx, dy) < 4) return;
      start.moved = true;
      suppressClick.current = true;
      event.currentTarget.setPointerCapture(event.pointerId);
      setDragging(true);
    }
    start.x = event.clientX;
    start.y = event.clientY;
    pan(dx, dy);
  }

  function release(event: PointerEvent<HTMLDivElement>) {
    if (pointer.current?.id !== event.pointerId) return;
    pointer.current = null;
    setDragging(false);
  }

  return (
    <div className="relative overflow-hidden rounded-lg border border-stone-200 bg-stone-50">
      <div ref={viewport} tabIndex={0} role="region" aria-label="좌석 배치도, 이동 및 확대 축소"
        className={`relative h-[clamp(17rem,52vw,26rem)] touch-none select-none overflow-clip focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-amber-600 ${dragging ? 'cursor-grabbing' : 'cursor-grab'}`}
        onPointerDown={event => {
          if (event.button !== 0 || !event.isPrimary) return;
          suppressClick.current = false;
          pointer.current = { id: event.pointerId, x: event.clientX, y: event.clientY, moved: false };
        }}
        onPointerMove={move} onPointerUp={release} onPointerCancel={release} onLostPointerCapture={release}
        onPointerLeave={event => { if (!pointer.current?.moved) release(event); }}
        onClickCapture={event => {
          if (!suppressClick.current || event.detail === 0) return;
          suppressClick.current = false;
          event.stopPropagation();
        }}
        onKeyDown={event => {
          switch (event.key) {
            case '+': case '=': zoom(1.25); break;
            case '-': zoom(0.8); break;
            case '0': fit(); break;
            case 'ArrowLeft': pan(40, 0); break;
            case 'ArrowRight': pan(-40, 0); break;
            case 'ArrowUp': pan(0, 40); break;
            case 'ArrowDown': pan(0, -40); break;
            default: return;
          }
          event.preventDefault();
        }}
        onFocusCapture={event => {
          if (event.target === event.currentTarget || !event.target.matches(':focus-visible')) return;
          const bounds = event.currentTarget.getBoundingClientRect();
          const target = event.target.getBoundingClientRect();
          const x = target.left < bounds.left ? bounds.left - target.left
            : target.right > bounds.right ? bounds.right - target.right : 0;
          const y = target.top < bounds.top ? bounds.top - target.top
            : target.bottom > bounds.bottom ? bounds.bottom - target.bottom : 0;
          if (x || y) pan(x, y);
        }}>
        <div className="absolute left-0 top-0 origin-top-left"
          style={{ transform: `translate(${view.x}px, ${view.y}px) scale(${view.scale})` }}>
          {children}
        </div>
      </div>
      {wheelHint && (
        <p aria-hidden className="pointer-events-none absolute inset-x-0 bottom-2 mx-auto w-fit rounded-md bg-stone-900/80 px-2.5 py-1 text-xs font-semibold text-white">
          Ctrl(⌘) + 휠로 확대·축소해요
        </p>
      )}
      <div className="absolute right-2 top-2 flex gap-1.5">
        <button className={control} type="button" aria-label="확대" onClick={() => zoom(1.25)}><Plus size={16} /></button>
        <button className={control} type="button" aria-label="축소" onClick={() => zoom(0.8)}><Minus size={16} /></button>
        <button className={control} type="button" aria-label="전체 보기" onClick={fit}><Maximize2 size={15} /></button>
      </div>
    </div>
  );
}
