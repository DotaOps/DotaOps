import { AuthLayout } from "@/components/auth/auth-layout";
import { RegisterForm } from "@/components/auth/register-form";

export default async function RegisterPage({
  searchParams
}: Readonly<{ searchParams: Promise<{ next?: string | string[] }> }>) {
  const { next } = await searchParams;
  return (
    <AuthLayout mode="register">
      <RegisterForm nextPath={Array.isArray(next) ? next[0] : next} />
    </AuthLayout>
  );
}
