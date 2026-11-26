/** 메일 템플릿의 빈자리. Spring(MailTemplateRenderer)이 같은 {{이름}} 형식으로 값을 채운다. */
export function slot(name: string): string {
  return `{{${name}}}`;
}
