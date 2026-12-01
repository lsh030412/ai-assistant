// 화면 골격. 각 화면의 기능은 해당 단계에서 만든다.
export default function Placeholder({ title }: { title: string }) {
  return (
    <>
      <h1>{title}</h1>
      <p>아직 준비 중인 화면입니다.</p>
    </>
  );
}
