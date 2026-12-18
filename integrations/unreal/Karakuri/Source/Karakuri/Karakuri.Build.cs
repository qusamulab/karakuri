using UnrealBuildTool;

public class Karakuri : ModuleRules
{
    public Karakuri(ReadOnlyTargetRules Target) : base(Target)
    {
        PCHUsage = PCHUsageMode.UseExplicitOrSharedPCHs;
        PublicDependencyModuleNames.AddRange(new[] { "Core", "CoreUObject", "Engine" });
        if (Target.Platform == UnrealTargetPlatform.Android)
            PrivateDependencyModuleNames.Add("Launch");
    }
}
