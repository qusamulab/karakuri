#include "KarakuriSubsystem.h"
#include "Modules/ModuleManager.h"

IMPLEMENT_MODULE(FDefaultModuleImpl, Karakuri)

#if PLATFORM_ANDROID && !UE_BUILD_SHIPPING
#include "Android/AndroidApplication.h"
#include "Android/AndroidJNI.h"

namespace
{
    // Keep JNI references local to the game-thread call, apart from the bridge itself.
    struct FBridgeCall
    {
        JNIEnv* Env = FAndroidApplication::GetJavaEnv();
        jobject Object;
        jclass Class;

        explicit FBridgeCall(void* Handle) : Object(static_cast<jobject>(Handle))
        {
            Env->PushLocalFrame(16);
            Class = Env->GetObjectClass(Object);
        }

        jmethodID Method(const char* Name, const char* Type)
        {
            return Env->GetMethodID(Class, Name, Type);
        }

        jstring Text(const FString& Value)
        {
            FTCHARToUTF16 Chars(*Value);
            return Env->NewString(reinterpret_cast<const jchar*>(Chars.Get()), Chars.Length());
        }

        FString Result(jobject Value)
        {
            return Value ? FJavaHelper::FStringFromLocalRef(Env, static_cast<jstring>(Value)) : FString();
        }

        ~FBridgeCall()
        {
            if (Env->ExceptionCheck())
            {
                Env->ExceptionDescribe();
                Env->ExceptionClear();
            }
            Env->PopLocalFrame(nullptr);
        }
    };
}
#endif

void UKarakuriSubsystem::Initialize(FSubsystemCollectionBase& Collection)
{
    Super::Initialize(Collection);
#if PLATFORM_ANDROID && !UE_BUILD_SHIPPING
    JNIEnv* Env = FAndroidApplication::GetJavaEnv();
    jclass Class = FAndroidApplication::FindJavaClass("io/github/qusamulab/karakuri/EngineBridge");
    if (!Class)
    {
        Env->ExceptionClear();
        return;
    }
    jobject Local = Env->NewObject(Class, Env->GetMethodID(Class, "<init>", "()V"));
    if (Local)
    {
        Bridge = Env->NewGlobalRef(Local);
        Env->DeleteLocalRef(Local);
    }
    Env->DeleteLocalRef(Class);
#endif
}

void UKarakuriSubsystem::RegisterField(const FString& Id, const FString& Label, const FString& Kind,
                                       const FString& Initial, const FString& Group)
{
#if PLATFORM_ANDROID && !UE_BUILD_SHIPPING
    if (!Bridge) return;
    FBridgeCall Call(Bridge);
    auto Method = Call.Method("register", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V");
    if (Method) Call.Env->CallVoidMethod(Call.Object, Method, Call.Text(Id), Call.Text(Label),
                                        Call.Text(Kind), Call.Text(Initial), Call.Text(Group));
#endif
}

FString UKarakuriSubsystem::SyncField(const FString& Id, const FString& Current)
{
#if PLATFORM_ANDROID && !UE_BUILD_SHIPPING
    if (Bridge)
    {
        FBridgeCall Call(Bridge);
        auto Method = Call.Method("sync", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;");
        if (Method) return Call.Result(Call.Env->CallObjectMethod(Call.Object, Method, Call.Text(Id), Call.Text(Current)));
    }
#endif
    return Current;
}

void UKarakuriSubsystem::AllowGameLink(bool bAllowEdits)
{
#if PLATFORM_ANDROID && !UE_BUILD_SHIPPING
    if (!Bridge) return;
    FBridgeCall Call(Bridge);
    auto Method = Call.Method("allow", "(Landroid/content/Context;Z)V");
    if (Method) Call.Env->CallVoidMethod(Call.Object, Method, FJavaWrapper::GameActivityThis, static_cast<jboolean>(bAllowEdits));
#endif
}

void UKarakuriSubsystem::RevokeGameLink()
{
#if PLATFORM_ANDROID && !UE_BUILD_SHIPPING
    if (!Bridge) return;
    FBridgeCall Call(Bridge);
    auto Method = Call.Method("revoke", "()V");
    if (Method) Call.Env->CallVoidMethod(Call.Object, Method);
#endif
}

FString UKarakuriSubsystem::LastLinkError() const
{
#if PLATFORM_ANDROID && !UE_BUILD_SHIPPING
    if (Bridge)
    {
        FBridgeCall Call(Bridge);
        auto Method = Call.Method("lastError", "()Ljava/lang/String;");
        if (Method) return Call.Result(Call.Env->CallObjectMethod(Call.Object, Method));
    }
#endif
    return TEXT("Android debug link unavailable");
}

void UKarakuriSubsystem::Deinitialize()
{
#if PLATFORM_ANDROID && !UE_BUILD_SHIPPING
    if (Bridge)
    {
        FBridgeCall Call(Bridge);
        auto Method = Call.Method("close", "()V");
        if (Method) Call.Env->CallVoidMethod(Call.Object, Method);
        Call.Env->DeleteGlobalRef(Call.Object);
        Bridge = nullptr;
    }
#endif
    Super::Deinitialize();
}
