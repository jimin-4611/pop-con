import React from 'react';
import { useMascotIcon } from './mascotIcon';

interface PopconLogoProps {
  className?: string;
  size?: 'sm' | 'md' | 'lg';
  showText?: boolean;
}

export const PopcornLogo: React.FC<PopconLogoProps> = ({
  className = '',
  size = 'md',
  showText = true,
}) => {
  const mascot = useMascotIcon();
  const iconSizes = {
    sm: 'w-8 h-8',
    md: 'w-10 h-10',
    lg: 'w-12 h-12',
  };

  const textSizes = {
    sm: 'text-lg',
    md: 'text-xl',
    lg: 'text-2xl',
  };

  return (
    <div className={`flex items-center gap-2.5 select-none ${className}`}>
      {/* 마스코트: 평소에는 계절, 행사 상세를 보는 동안에는 그 행사 카테고리 */}
      <img
        key={mascot.src}
        src={mascot.src}
        alt={mascot.label}
        draggable={false}
        className={`${iconSizes[size]} flex-shrink-0 object-contain transition-transform hover:scale-110 active:scale-95 duration-200 cursor-pointer`}
      />

      {/* Brand Wordmark Typography */}
      {showText && (
        <div className="flex flex-col text-left">
          <div className="flex items-center gap-1.5">
            <span className={`font-black tracking-tight text-stone-900 leading-none ${textSizes[size]}`}>
              팝콘
            </span>
            <span className="max-[380px]:hidden text-[10px] font-bold px-2 py-0.5 rounded-full bg-rose-100 text-rose-700 border border-rose-200 tracking-wider">
              pop-con
            </span>
          </div>
          <span className="text-[10px] text-stone-400 font-semibold tracking-tight mt-0.5">
            POP &amp; CONNECT ✨
          </span>
        </div>
      )}
    </div>
  );
};
