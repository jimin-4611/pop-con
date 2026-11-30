import { useState } from 'react';
import { X } from 'lucide-react';

/** 태그 개수·태그당 글자 수 (서버 Policy.EVENT_MAX_TAGS, EVENT_TAG_MAX_LENGTH) */
export const MAX_TAGS = 10;
export const TAG_MAX_LENGTH = 30;

/** 앞의 #과 공백을 지운 태그. 서버 EventExtrasWriter.validTags와 같은 규칙 */
export function cleanTag(raw: string) {
  return raw.trim().replace(/^#+/, '').trim();
}

/**
 * [P][C-05] 소개 태그 입력. Enter나 쉼표로 하나씩 넣고 ×로 지운다.
 * 같은 태그(대소문자 무시)는 한 번만 들어간다.
 */
export function TagInput({ tags, onChange, inputClassName }: {
  tags: string[];
  onChange: (tags: string[]) => void;
  inputClassName: string;
}) {
  const [text, setText] = useState('');
  const full = tags.length >= MAX_TAGS;

  function add(raw: string) {
    const tag = cleanTag(raw).slice(0, TAG_MAX_LENGTH);
    setText('');
    if (!tag || full || tags.some(t => t.toLowerCase() === tag.toLowerCase())) return;
    onChange([...tags, tag]);
  }

  return (
    <div className="space-y-2">
      {tags.length > 0 && (
        <ul className="flex flex-wrap gap-1.5" aria-label="입력한 태그">
          {tags.map(tag => (
            <li key={tag} className="inline-flex items-center gap-1 rounded-full bg-stone-100 px-2.5 py-1 text-xs font-bold text-stone-800">
              #{tag}
              <button type="button" aria-label={`${tag} 태그 지우기`} onClick={() => onChange(tags.filter(t => t !== tag))}
                className="cursor-pointer rounded-full p-0.5 text-stone-500 hover:bg-stone-200 hover:text-stone-900">
                <X size={12} />
              </button>
            </li>
          ))}
        </ul>
      )}
      <input type="text" value={text} disabled={full} maxLength={TAG_MAX_LENGTH + 1}
        placeholder={full ? `태그는 ${MAX_TAGS}개까지 넣을 수 있어요` : '태그를 입력하고 Enter (예: 뮤지컬, 가족)'}
        onChange={e => {
          const value = e.target.value;
          if (value.includes(',')) value.split(',').forEach(add);
          else setText(value);
        }}
        onKeyDown={e => {
          // 한글 조합 중 Enter는 글자 확정이라 넘긴다
          if (e.key === 'Enter' && !e.nativeEvent.isComposing) {
            e.preventDefault();
            add(text);
          } else if (e.key === 'Backspace' && !text && tags.length) {
            onChange(tags.slice(0, -1));
          }
        }}
        onBlur={() => text.trim() && add(text)}
        className={inputClassName} />
      <p className="text-xs font-normal text-stone-500">{tags.length} / {MAX_TAGS}개 · 태그당 {TAG_MAX_LENGTH}자까지</p>
    </div>
  );
}
